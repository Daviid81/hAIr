package es.hair.backend.auth;

import es.hair.backend.auth.exception.RepositorioException;
import es.hair.backend.common.JsonSafeId;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.Objects;

@Repository
public class ReservaCorreoDao {

    private final JdbcTemplate jdbcTemplate;

    public ReservaCorreoDao(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Transactional
    public long reservar(String emailOriginal, String firebaseUid, Long usuarioId,
                         String claveIdempotencia, LocalDateTime expiraEn) {
        Objects.requireNonNull(emailOriginal, "El correo original es obligatorio");
        Objects.requireNonNull(firebaseUid, "El UID de Firebase es obligatorio");
        Objects.requireNonNull(usuarioId, "El usuario local es obligatorio");
        Objects.requireNonNull(claveIdempotencia, "La clave de idempotencia es obligatoria");
        Objects.requireNonNull(expiraEn, "La fecha de expiración es obligatoria");
        if (emailOriginal.isEmpty() || emailOriginal.length() > 254
                || Character.isWhitespace(emailOriginal.charAt(0))
                || Character.isSpaceChar(emailOriginal.charAt(0))
                || Character.isWhitespace(emailOriginal.charAt(emailOriginal.length() - 1))
                || Character.isSpaceChar(emailOriginal.charAt(emailOriginal.length() - 1))
                || emailOriginal.getBytes(StandardCharsets.UTF_8).length > 1016) {
            throw new IllegalArgumentException(
                    "El correo debe tener entre 1 y 254 caracteres y no llevar espacios externos.");
        }
        if (claveIdempotencia.isEmpty() || claveIdempotencia.codePointCount(
                0, claveIdempotencia.length()) > 128) {
            throw new IllegalArgumentException(
                    "La clave de idempotencia debe contener entre 1 y 128 caracteres.");
        }
        JsonSafeId.require(usuarioId);

        KeyHolder keyHolder = new GeneratedKeyHolder();
        int inserted = jdbcTemplate.update(connection -> {
            PreparedStatement statement = connection.prepareStatement("""
                    INSERT INTO reserva_correo
                        (email_original, firebase_uid, usuario_id, clave_idempotencia, estado, expira_en)
                    VALUES (?, ?, ?, ?, 'RESERVADO', ?)
                    """, Statement.RETURN_GENERATED_KEYS);
            statement.setString(1, emailOriginal);
            statement.setString(2, firebaseUid);
            statement.setLong(3, usuarioId);
            statement.setString(4, claveIdempotencia);
            statement.setTimestamp(5, Timestamp.valueOf(expiraEn));
            return statement;
        }, keyHolder);
        if (inserted != 1) {
            throw new RepositorioException("No se pudo crear la reserva de correo");
        }

        Number generatedId = keyHolder.getKey();
        if (generatedId == null) {
            throw new RepositorioException("La base de datos no devolvió el id de la reserva de correo");
        }
        long reservaId = JsonSafeId.require(generatedId.longValue());
        jdbcTemplate.update("""
                INSERT INTO correo_reserva_activa (email_original, reserva_id, usuario_id)
                VALUES (?, ?, ?)
                """, emailOriginal, reservaId, usuarioId);
        return reservaId;
    }

    @Transactional
    public void marcarError(long reservaId) {
        JsonSafeId.require(reservaId);
        EstadoReservaCorreo estado = buscarEstadoBloqueado(reservaId);
        if (estado == EstadoReservaCorreo.ERROR) {
            return;
        }
        if (estado != EstadoReservaCorreo.RESERVADO) {
            throw new RepositorioException("Solo una reserva vigente puede marcarse como error");
        }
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
        EstadoReservaCorreo estado = buscarEstadoBloqueado(reservaId);
        if (estado == EstadoReservaCorreo.LIBERADO) {
            jdbcTemplate.update("DELETE FROM correo_reserva_activa WHERE reserva_id = ?", reservaId);
            return;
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

    private EstadoReservaCorreo buscarEstadoBloqueado(long reservaId) {
        return jdbcTemplate.query("""
                SELECT estado FROM reserva_correo WHERE id = ? FOR UPDATE
                """, (ResultSet resultSet) -> {
            if (!resultSet.next()) {
                throw new RepositorioException("No se encontró la reserva de correo");
            }
            return EstadoReservaCorreo.valueOf(resultSet.getString("estado"));
        }, reservaId);
    }
}
