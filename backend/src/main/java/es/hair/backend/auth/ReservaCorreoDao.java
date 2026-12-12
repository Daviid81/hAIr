package es.hair.backend.auth;

import es.hair.backend.auth.exception.RepositorioException;
import es.hair.backend.common.JsonSafeId;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

@Repository
public class ReservaCorreoDao {

    private final JdbcTemplate jdbcTemplate;

    public ReservaCorreoDao(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Transactional
    public long reservar(String emailOriginal, String firebaseUid, Long usuarioId,
                         String claveIdempotencia, LocalDateTime expiraEn) {
        validarEntrada(emailOriginal, firebaseUid, usuarioId, claveIdempotencia, expiraEn);

        KeyHolder keyHolder = new GeneratedKeyHolder();
        long reservaId;
        try {
            int inserted = jdbcTemplate.update(connection -> {
                PreparedStatement statement = connection.prepareStatement("""
                        INSERT INTO reserva_correo
                            (email_original, firebase_uid, usuario_id,
                             clave_idempotencia, estado, expira_en)
                        VALUES (?, ?, ?, ?, 'RESERVADO', ?)
                        """, Statement.RETURN_GENERATED_KEYS);
                statement.setString(1, emailOriginal);
                statement.setString(2, firebaseUid);
                statement.setLong(3, usuarioId);
                statement.setString(4, claveIdempotencia);
                statement.setTimestamp(5, Timestamp.valueOf(expiraEn.withNano(0)));
                return statement;
            }, keyHolder);
            if (inserted != 1) {
                throw new RepositorioException("No se pudo crear la reserva de correo");
            }

            Number generatedId = keyHolder.getKey();
            if (generatedId == null) {
                throw new RepositorioException("La base de datos no devolvió el id de la reserva de correo");
            }
            reservaId = JsonSafeId.require(generatedId.longValue());
        } catch (DuplicateKeyException e) {
            return recuperarReintentoIdempotente(
                    emailOriginal, firebaseUid, usuarioId, claveIdempotencia, expiraEn, e);
        } catch (DataIntegrityViolationException e) {
            throw new RepositorioException(
                    "La reserva no corresponde a un usuario válido", e);
        } catch (DataAccessException e) {
            throw new RepositorioException("No se pudo crear la reserva de correo", e);
        }

        try {
            int associated = jdbcTemplate.update("""
                    INSERT INTO correo_reserva_activa (email_original, reserva_id, usuario_id)
                    VALUES (?, ?, ?)
                    """, emailOriginal, reservaId, usuarioId);
            if (associated != 1) {
                throw new RepositorioException(
                        "No se pudo asociar la reserva al correo y al usuario");
            }
        } catch (DuplicateKeyException e) {
            throw new ConflictoReservaCorreoException(
                    "El correo ya tiene una reserva activa", e);
        } catch (DataIntegrityViolationException e) {
            throw new RepositorioException(
                    "La reserva, el correo y el usuario no corresponden", e);
        } catch (DataAccessException e) {
            throw new RepositorioException(
                    "No se pudo crear la asociación activa de la reserva", e);
        }
        return reservaId;
    }

    @Transactional
    public void marcarError(long reservaId) {
        JsonSafeId.require(reservaId);
        EstadoReservaCorreo estado = buscarReservaBloqueada(reservaId).estado();
        if (estado == EstadoReservaCorreo.ERROR) {
            exigirAsociacionActiva(reservaId);
            return;
        }
        if (estado != EstadoReservaCorreo.RESERVADO) {
            throw new RepositorioException("Solo una reserva vigente puede marcarse como error");
        }
        exigirAsociacionActiva(reservaId);
        int updated = jdbcTemplate.update("""
                UPDATE reserva_correo SET estado = 'ERROR'
                WHERE id = ? AND estado = 'RESERVADO'
                """, reservaId);
        if (updated != 1) {
            throw new RepositorioException("No se pudo marcar la reserva de correo como error");
        }
    }

    @Transactional
    public void liberar(long reservaId) {
        JsonSafeId.require(reservaId);
        EstadoReservaCorreo estado = buscarReservaBloqueada(reservaId).estado();
        if (estado == EstadoReservaCorreo.LIBERADO) {
            if (tieneAsociacionActiva(reservaId)) {
                throw new RepositorioException(
                        "Una reserva LIBERADO conserva una asociación activa");
            }
            return;
        }
        if (estado != EstadoReservaCorreo.RESERVADO && estado != EstadoReservaCorreo.ERROR) {
            throw new RepositorioException("Estado de reserva no válido para liberar el correo");
        }

        int deleted = jdbcTemplate.update(
                "DELETE FROM correo_reserva_activa WHERE reserva_id = ?", reservaId);
        if (deleted != 1) {
            throw new RepositorioException("La reserva no tiene una retención activa que liberar");
        }
        int updated = jdbcTemplate.update("""
                UPDATE reserva_correo SET estado = 'LIBERADO'
                WHERE id = ? AND estado IN ('RESERVADO', 'ERROR')
                """, reservaId);
        if (updated != 1) {
            throw new RepositorioException("No se pudo completar la liberación de la reserva de correo");
        }
    }

    @Transactional
    public boolean reintentar(long reservaId, LocalDateTime instante) {
        JsonSafeId.require(reservaId);
        Objects.requireNonNull(instante, "El instante de reintento es obligatorio");
        ReservaCorreo reserva = buscarReservaBloqueada(reservaId);
        if (reserva.estado() == EstadoReservaCorreo.RESERVADO) {
            exigirAsociacionActiva(reservaId);
            return true;
        }
        if (reserva.estado() != EstadoReservaCorreo.ERROR) {
            throw new RepositorioException("Solo una reserva ERROR puede reintentarse");
        }
        if (!tieneAsociacionActiva(reservaId, reserva.emailOriginal(), reserva.usuarioId())) {
            throw new RepositorioException("La reserva ERROR no conserva su asociación activa");
        }
        if (!reserva.expiraEn().isAfter(instante)) {
            return false;
        }

        int updated = jdbcTemplate.update("""
                UPDATE reserva_correo SET estado = 'RESERVADO'
                WHERE id = ? AND estado = 'ERROR' AND expira_en > ?
                """, reservaId, Timestamp.valueOf(instante));
        if (updated != 1) {
            throw new RepositorioException("No se pudo reactivar la reserva para su reintento");
        }
        return true;
    }

    @Transactional
    public Optional<ReservaCorreo> buscarReservaActiva(Long usuarioId, String emailOriginal) {
        JsonSafeId.require(Objects.requireNonNull(usuarioId, "El usuario local es obligatorio"));
        Objects.requireNonNull(emailOriginal, "El correo original es obligatorio");
        try {
            List<ReservaCorreo> reservas = jdbcTemplate.query("""
                    SELECT r.id, r.email_original, r.firebase_uid, r.usuario_id,
                           r.clave_idempotencia, r.estado, r.expira_en
                    FROM correo_reserva_activa a
                    JOIN reserva_correo r
                      ON r.id = a.reserva_id
                     AND r.email_original = a.email_original
                     AND r.usuario_id = a.usuario_id
                    WHERE a.usuario_id = ? AND a.email_original = ?
                    FOR UPDATE
                    """, (result, rowNum) -> new ReservaCorreo(
                    JsonSafeId.require(result.getLong("id")),
                    result.getString("email_original"),
                    result.getString("firebase_uid"),
                    JsonSafeId.require(result.getLong("usuario_id")),
                    result.getString("clave_idempotencia"),
                    EstadoReservaCorreo.valueOf(result.getString("estado")),
                    result.getTimestamp("expira_en").toLocalDateTime()),
                    usuarioId, emailOriginal);
            if (reservas.size() > 1) {
                throw new RepositorioException(
                        "Un usuario tiene varias reservas activas para el mismo correo");
            }
            return reservas.stream().findFirst();
        } catch (DataAccessException e) {
            throw new RepositorioException("No se pudo consultar la reserva activa del correo", e);
        }
    }

    @Transactional(readOnly = true)
    public List<ReservaCorreoPendiente> buscarErroresPendientes(int limite) {
        if (limite < 1) {
            throw new IllegalArgumentException("El límite debe ser mayor que cero");
        }
        try {
            return jdbcTemplate.query("""
                    SELECT r.id, r.email_original, r.firebase_uid, r.usuario_id,
                           r.clave_idempotencia, r.expira_en,
                           a.reserva_id IS NOT NULL AS tiene_asociacion_activa
                    FROM reserva_correo r
                    LEFT JOIN correo_reserva_activa a
                      ON a.reserva_id = r.id
                     AND a.email_original = r.email_original
                     AND a.usuario_id = r.usuario_id
                    WHERE r.estado = 'ERROR'
                    ORDER BY r.updated_at, r.id
                    LIMIT ?
                    """, (result, rowNum) -> {
                if (!result.getBoolean("tiene_asociacion_activa")) {
                    throw new RepositorioException(
                            "Una reserva ERROR no conserva su asociación activa");
                }
                Timestamp expiration = result.getTimestamp("expira_en");
                return new ReservaCorreoPendiente(
                        JsonSafeId.require(result.getLong("id")),
                        result.getString("email_original"),
                        result.getString("firebase_uid"),
                        JsonSafeId.require(result.getLong("usuario_id")),
                        result.getString("clave_idempotencia"),
                        expiration == null ? null : expiration.toLocalDateTime());
            }, limite);
        } catch (DataAccessException e) {
            throw new RepositorioException(
                    "No se pudieron consultar las reservas de correo pendientes", e);
        }
    }

    private void validarEntrada(String emailOriginal, String firebaseUid, Long usuarioId,
                                String claveIdempotencia, LocalDateTime expiraEn) {
        Objects.requireNonNull(emailOriginal, "El correo original es obligatorio");
        Objects.requireNonNull(firebaseUid, "El UID de Firebase es obligatorio");
        Objects.requireNonNull(usuarioId, "El usuario local es obligatorio");
        Objects.requireNonNull(claveIdempotencia, "La clave de idempotencia es obligatoria");
        Objects.requireNonNull(expiraEn, "La fecha de expiración es obligatoria");
        if (emailOriginal.isEmpty() || emailOriginal.length() > 254
                || esEspacioEnBlanco(emailOriginal.charAt(0))
                || esEspacioEnBlanco(emailOriginal.charAt(emailOriginal.length() - 1))
                || emailOriginal.getBytes(StandardCharsets.UTF_8).length > 1016) {
            throw new IllegalArgumentException(
                    "El correo debe tener entre 1 y 254 caracteres y no llevar espacios externos.");
        }
        if (claveIdempotencia.isEmpty() || claveIdempotencia.codePointCount(
                0, claveIdempotencia.length()) > 128) {
            throw new IllegalArgumentException(
                    "La clave de idempotencia debe contener entre 1 y 128 caracteres.");
        }
        if (firebaseUid.isEmpty() || firebaseUid.length() > 128) {
            throw new IllegalArgumentException(
                    "El UID de Firebase debe contener entre 1 y 128 caracteres.");
        }
        JsonSafeId.require(usuarioId);
    }

    private boolean esEspacioEnBlanco(char character) {
        return Character.isWhitespace(character) || Character.isSpaceChar(character);
    }

    private long recuperarReintentoIdempotente(
            String emailOriginal, String firebaseUid, Long usuarioId,
            String claveIdempotencia, LocalDateTime expiraEn, DuplicateKeyException duplicate) {
        ReservaCorreo existente = buscarPorUsuarioYClave(usuarioId, claveIdempotencia)
                .orElseThrow(() -> new ConflictoReservaCorreoException(
                        "La reserva entra en conflicto con una restricción de unicidad", duplicate));
        if (!existente.emailOriginal().equals(emailOriginal)
                || !existente.firebaseUid().equals(firebaseUid)
                || !existente.usuarioId().equals(usuarioId)
                || !existente.expiraEn().equals(expiraEn.withNano(0))) {
            throw new ConflictoReservaCorreoException(
                    "La clave de idempotencia ya se utilizó con otros datos", duplicate);
        }

        boolean asociacionActiva = tieneAsociacionActiva(
                existente.id(), existente.emailOriginal(), existente.usuarioId());
        if (existente.estado() == EstadoReservaCorreo.LIBERADO) {
            if (asociacionActiva) {
                throw new RepositorioException(
                        "Una reserva LIBERADO conserva una asociación activa");
            }
        } else if (!asociacionActiva) {
            throw new RepositorioException(
                    "La reserva existente no conserva su asociación activa");
        }
        return existente.id();
    }

    @Transactional
    public Optional<ReservaCorreo> buscarPorUsuarioYClave(Long usuarioId, String claveIdempotencia) {
        JsonSafeId.require(Objects.requireNonNull(usuarioId, "El usuario local es obligatorio"));
        Objects.requireNonNull(claveIdempotencia, "La clave de idempotencia es obligatoria");
        try {
            List<ReservaCorreo> existentes = jdbcTemplate.query("""
                    SELECT id, email_original, firebase_uid, usuario_id, clave_idempotencia,
                           estado, expira_en
                    FROM reserva_correo
                    WHERE usuario_id = ? AND clave_idempotencia = ?
                    FOR UPDATE
                    """, (result, rowNum) -> new ReservaCorreo(
                    JsonSafeId.require(result.getLong("id")),
                    result.getString("email_original"),
                    result.getString("firebase_uid"),
                    JsonSafeId.require(result.getLong("usuario_id")),
                    result.getString("clave_idempotencia"),
                    EstadoReservaCorreo.valueOf(result.getString("estado")),
                    result.getTimestamp("expira_en").toLocalDateTime()),
                    usuarioId, claveIdempotencia);
            if (existentes.size() > 1) {
                throw new RepositorioException(
                        "La clave de idempotencia tiene más de una reserva");
            }
            return existentes.stream().findFirst();
        } catch (DataAccessException e) {
            throw new RepositorioException(
                    "No se pudo recuperar la reserva de correo existente", e);
        }
    }

    private boolean tieneAsociacionActiva(long reservaId) {
        try {
            return !jdbcTemplate.query("""
                    SELECT 1 FROM correo_reserva_activa WHERE reserva_id = ?
                    """, (result, rowNum) -> result.getInt(1), reservaId).isEmpty();
        } catch (DataAccessException e) {
            throw new RepositorioException(
                    "No se pudo comprobar la asociación activa de la reserva", e);
        }
    }

    private boolean tieneAsociacionActiva(long reservaId, String emailOriginal, Long usuarioId) {
        try {
            return !jdbcTemplate.query("""
                    SELECT 1
                    FROM correo_reserva_activa
                    WHERE reserva_id = ?
                      AND email_original = ?
                      AND usuario_id = ?
                    """, (result, rowNum) -> result.getInt(1),
                    reservaId, emailOriginal, usuarioId).isEmpty();
        } catch (DataAccessException e) {
            throw new RepositorioException(
                    "No se pudo comprobar la asociación activa de la reserva", e);
        }
    }

    private void exigirAsociacionActiva(long reservaId) {
        if (!tieneAsociacionActiva(reservaId)) {
            throw new RepositorioException(
                    "La reserva vigente no conserva su asociación activa");
        }
    }

    private ReservaCorreo buscarReservaBloqueada(long reservaId) {
        try {
            return jdbcTemplate.query("""
                    SELECT id, email_original, firebase_uid, usuario_id, clave_idempotencia,
                           estado, expira_en
                    FROM reserva_correo WHERE id = ? FOR UPDATE
                    """, (ResultSet resultSet) -> {
                if (!resultSet.next()) {
                    throw new RepositorioException("No se encontró la reserva de correo");
                }
                return new ReservaCorreo(
                        JsonSafeId.require(resultSet.getLong("id")),
                        resultSet.getString("email_original"),
                        resultSet.getString("firebase_uid"),
                        JsonSafeId.require(resultSet.getLong("usuario_id")),
                        resultSet.getString("clave_idempotencia"),
                        EstadoReservaCorreo.valueOf(resultSet.getString("estado")),
                        resultSet.getTimestamp("expira_en").toLocalDateTime());
            }, reservaId);
        } catch (DataAccessException e) {
            throw new RepositorioException("No se pudo consultar la reserva de correo", e);
        }
    }

    public record ReservaCorreoPendiente(
            Long id,
            String emailOriginal,
            String firebaseUid,
            Long usuarioId,
            String claveIdempotencia,
            LocalDateTime expiraEn) {
    }

    public record ReservaCorreo(
            Long id,
            String emailOriginal,
            String firebaseUid,
            Long usuarioId,
            String claveIdempotencia,
            EstadoReservaCorreo estado,
            LocalDateTime expiraEn) {
    }

    public static class ConflictoReservaCorreoException extends RuntimeException {

        private static final long serialVersionUID = 1L;

        public ConflictoReservaCorreoException(String message) {
            super(message);
        }

        public ConflictoReservaCorreoException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
