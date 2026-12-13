package es.hair.backend.auth;

import es.hair.backend.auth.exception.RepositorioException;
import es.hair.backend.common.JsonSafeId;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Repository
public class UsuarioEliminacionDao {

    private final JdbcTemplate jdbcTemplate;

    public UsuarioEliminacionDao(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate);
    }

    public Long crearSolicitud(Long usuarioId, String firebaseUid) {
        JsonSafeId.require(Objects.requireNonNull(usuarioId, "El usuario es obligatorio"));
        Objects.requireNonNull(firebaseUid, "El UID de Firebase es obligatorio");
        KeyHolder keyHolder = new GeneratedKeyHolder();
        try {
            int inserted = jdbcTemplate.update(connection -> {
                PreparedStatement statement = connection.prepareStatement("""
                        INSERT INTO usuario_eliminacion_pendiente (usuario_id, firebase_uid)
                        VALUES (?, ?)
                        """, Statement.RETURN_GENERATED_KEYS);
                statement.setLong(1, usuarioId);
                statement.setString(2, firebaseUid);
                return statement;
            }, keyHolder);
            if (inserted != 1) {
                throw new RepositorioException("No se pudo crear la solicitud de eliminación");
            }
            Number id = keyHolder.getKey();
            if (id == null) {
                throw new RepositorioException("La base de datos no devolvió el ID de eliminación");
            }
            return JsonSafeId.require(id.longValue());
        } catch (DataAccessException e) {
            throw new RepositorioException("No se pudo crear la solicitud de eliminación", e);
        }
    }

    public boolean existeSolicitud(Long usuarioId) {
        JsonSafeId.require(Objects.requireNonNull(usuarioId, "El usuario es obligatorio"));
        try {
            return Boolean.TRUE.equals(jdbcTemplate.queryForObject("""
                    SELECT EXISTS(
                        SELECT 1 FROM usuario_eliminacion_pendiente WHERE usuario_id = ?
                    )
                    """, Boolean.class, usuarioId));
        } catch (DataAccessException e) {
            throw new RepositorioException("No se pudo consultar la solicitud de eliminación", e);
        }
    }

    @Transactional
    public List<TrabajoEliminacion> reclamarPendientes(
            LocalDateTime ahora, LocalDateTime leaseHasta, int limite) {
        Objects.requireNonNull(ahora, "El instante actual es obligatorio");
        Objects.requireNonNull(leaseHasta, "El vencimiento del lease es obligatorio");
        if (!leaseHasta.isAfter(ahora) || limite < 1) {
            throw new IllegalArgumentException("El lease y el límite de reclamación no son válidos");
        }

        try {
            List<TrabajoEliminacion> candidatos = jdbcTemplate.query("""
                    SELECT id, usuario_id, firebase_uid, intentos
                    FROM usuario_eliminacion_pendiente
                    WHERE (estado = 'PENDIENTE' AND proximo_intento_en <= ?)
                       OR (estado = 'EN_PROCESO' AND lease_hasta <= ?)
                    ORDER BY proximo_intento_en, id
                    LIMIT ?
                    FOR UPDATE SKIP LOCKED
                    """, (result, rowNum) -> new TrabajoEliminacion(
                    JsonSafeId.require(result.getLong("id")),
                    JsonSafeId.require(result.getLong("usuario_id")),
                    result.getString("firebase_uid"),
                    result.getInt("intentos"),
                    null), ahora, ahora, limite);

            List<TrabajoEliminacion> reclamados = new ArrayList<>();
            for (TrabajoEliminacion candidato : candidatos) {
                String leaseToken = UUID.randomUUID().toString();
                int updated = jdbcTemplate.update("""
                        UPDATE usuario_eliminacion_pendiente
                        SET estado = 'EN_PROCESO',
                            intentos = intentos + 1,
                            lease_token = ?,
                            lease_hasta = ?,
                            ultimo_error = NULL
                        WHERE id = ?
                        """, leaseToken, leaseHasta, candidato.id());
                if (updated != 1) {
                    throw new RepositorioException(
                            "No se pudo reclamar la solicitud de eliminación " + candidato.id());
                }
                reclamados.add(new TrabajoEliminacion(
                        candidato.id(),
                        candidato.usuarioId(),
                        Objects.requireNonNull(candidato.firebaseUid()),
                        candidato.intentos() + 1,
                        leaseToken));
            }
            return List.copyOf(reclamados);
        } catch (DataAccessException e) {
            throw new RepositorioException("No se pudieron reclamar solicitudes de eliminación", e);
        }
    }

    @Transactional
    public boolean marcarCompletada(TrabajoEliminacion trabajo, LocalDateTime completadaEn) {
        Objects.requireNonNull(trabajo, "El trabajo de eliminación es obligatorio");
        Objects.requireNonNull(completadaEn, "La fecha de finalización es obligatoria");
        try {
            List<Long> propietarios = jdbcTemplate.query("""
                    SELECT usuario_id
                    FROM usuario_eliminacion_pendiente
                    WHERE id = ? AND estado = 'EN_PROCESO' AND lease_token = ?
                    FOR UPDATE
                    """, (result, rowNum) -> JsonSafeId.require(result.getLong(1)),
                    trabajo.id(), trabajo.leaseToken());
            if (propietarios.isEmpty()) {
                return false;
            }
            Long usuarioId = propietarios.getFirst();
            if (!usuarioId.equals(trabajo.usuarioId())) {
                throw new RepositorioException("La solicitud de eliminación cambió de propietario");
            }

            jdbcTemplate.update("DELETE FROM correo_reserva_activa WHERE usuario_id = ?", usuarioId);
            jdbcTemplate.update("DELETE FROM reserva_correo WHERE usuario_id = ?", usuarioId);
            int usuarioActualizado = jdbcTemplate.update("""
                    UPDATE usuario
                    SET nombre = 'Cuenta eliminada',
                        apellidos = '',
                        email = CONCAT('eliminado+', id, '@deleted.invalid'),
                        telefono = NULL,
                        firebase_uid = CONCAT('deleted-', id),
                        estado = 'INACTIVO'
                    WHERE id = ? AND firebase_uid = ? AND estado = 'INACTIVO'
                    """, usuarioId, trabajo.firebaseUid());
            if (usuarioActualizado != 1) {
                throw new RepositorioException(
                        "No se pudo anonimizar la cuenta tras eliminar Firebase");
            }
            int solicitudActualizada = jdbcTemplate.update("""
                    UPDATE usuario_eliminacion_pendiente
                    SET estado = 'COMPLETADA',
                        firebase_uid = NULL,
                        lease_token = NULL,
                        lease_hasta = NULL,
                        ultimo_error = NULL,
                        completada_en = ?,
                        proximo_intento_en = ?
                    WHERE id = ? AND estado = 'EN_PROCESO' AND lease_token = ?
                    """, completadaEn, completadaEn, trabajo.id(), trabajo.leaseToken());
            if (solicitudActualizada != 1) {
                throw new RepositorioException(
                        "No se pudo completar la solicitud de eliminación");
            }
            return true;
        } catch (DataAccessException e) {
            throw new RepositorioException("No se pudo finalizar la eliminación de la cuenta", e);
        }
    }

    @Transactional
    public boolean programarReintento(
            TrabajoEliminacion trabajo, LocalDateTime proximoIntento, String codigoError) {
        Objects.requireNonNull(trabajo, "El trabajo de eliminación es obligatorio");
        Objects.requireNonNull(proximoIntento, "La fecha del reintento es obligatoria");
        Objects.requireNonNull(codigoError, "El código del error es obligatorio");
        String errorAcotado = codigoError.length() > 1000
                ? codigoError.substring(0, 1000)
                : codigoError;
        try {
            return jdbcTemplate.update("""
                    UPDATE usuario_eliminacion_pendiente
                    SET estado = 'PENDIENTE',
                        proximo_intento_en = ?,
                        lease_token = NULL,
                        lease_hasta = NULL,
                        ultimo_error = ?
                    WHERE id = ? AND estado = 'EN_PROCESO' AND lease_token = ?
                    """, proximoIntento, errorAcotado, trabajo.id(), trabajo.leaseToken()) == 1;
        } catch (DataAccessException e) {
            throw new RepositorioException("No se pudo programar el reintento de eliminación", e);
        }
    }

    public record TrabajoEliminacion(
            Long id,
            Long usuarioId,
            String firebaseUid,
            int intentos,
            String leaseToken) {
    }
}
