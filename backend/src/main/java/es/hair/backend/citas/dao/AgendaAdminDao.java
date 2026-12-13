package es.hair.backend.citas.dao;

import es.hair.backend.auth.exception.RepositorioException;
import es.hair.backend.common.JsonSafeId;
import es.hair.backend.citas.CitasException;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

@Repository
public class AgendaAdminDao {

    private final JdbcTemplate jdbcTemplate;

    public AgendaAdminDao(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate);
    }

    public List<DiaBloqueado> buscarDiasBloqueados(LocalDate desde, LocalDate hasta) {
        Objects.requireNonNull(desde, "La fecha inicial es obligatoria");
        Objects.requireNonNull(hasta, "La fecha final es obligatoria");
        try {
            return jdbcTemplate.query("""
                    SELECT fecha, motivo
                    FROM dia_bloqueado
                    WHERE fecha >= ? AND fecha <= ?
                    ORDER BY fecha
                    """, (result, rowNum) -> new DiaBloqueado(
                    result.getObject("fecha", LocalDate.class),
                    result.getString("motivo")), desde, hasta);
        } catch (DataAccessException e) {
            throw new RepositorioException("No se pudieron consultar los días bloqueados", e);
        }
    }

    public List<BloqueoHorario> buscarBloqueosHorario(LocalDate desde, LocalDate hasta) {
        Objects.requireNonNull(desde, "La fecha inicial es obligatoria");
        Objects.requireNonNull(hasta, "La fecha final es obligatoria");
        try {
            return jdbcTemplate.query("""
                    SELECT id, fecha, hora_inicio, hora_fin, motivo
                    FROM bloqueo_horario
                    WHERE fecha >= ? AND fecha <= ?
                    ORDER BY fecha, hora_inicio, id
                    """, AgendaAdminDao::mapearBloqueo, desde, hasta);
        } catch (DataAccessException e) {
            throw new RepositorioException("No se pudieron consultar los bloqueos horarios", e);
        }
    }

    public Optional<BloqueoHorario> buscarBloqueoHorarioPorId(Long id) {
        Objects.requireNonNull(id, "El ID del bloqueo es obligatorio");
        JsonSafeId.require(id);
        return buscarBloqueoHorario(id, false);
    }

    public Optional<BloqueoHorario> buscarBloqueoHorarioPorIdParaActualizar(Long id) {
        Objects.requireNonNull(id, "El ID del bloqueo es obligatorio");
        JsonSafeId.require(id);
        return buscarBloqueoHorario(id, true);
    }

    private Optional<BloqueoHorario> buscarBloqueoHorario(Long id, boolean bloquear) {
        String sql = """
                SELECT id, fecha, hora_inicio, hora_fin, motivo
                FROM bloqueo_horario
                WHERE id = ?
                """ + (bloquear ? " FOR UPDATE" : "");
        try {
            return jdbcTemplate.query(sql, AgendaAdminDao::mapearBloqueo, id)
                    .stream()
                    .findFirst();
        } catch (DataAccessException e) {
            throw new RepositorioException("No se pudo consultar el bloqueo horario", e);
        }
    }

    public int insertarDiaBloqueado(LocalDate fecha, String motivo) {
        Objects.requireNonNull(fecha, "La fecha del cierre es obligatoria");
        try {
            return jdbcTemplate.update(
                    "INSERT INTO dia_bloqueado (fecha, motivo) VALUES (?, ?)", fecha, motivo);
        } catch (DuplicateKeyException e) {
            throw e;
        } catch (DataAccessException e) {
            throw new RepositorioException("No se pudo crear el día bloqueado", e);
        }
    }

    public Long insertarArchivoBloqueo(
            Long adminId,
            String nombreOriginal,
            String nombreAlmacenado,
            long tamanoBytes,
            String hashSha256,
            YearMonth mes,
            int diasImportados) {
        JsonSafeId.require(Objects.requireNonNull(adminId, "El administrador es obligatorio"));
        KeyHolder keyHolder = new GeneratedKeyHolder();
        try {
            int inserted = jdbcTemplate.update(connection -> {
                PreparedStatement statement = connection.prepareStatement("""
                        INSERT INTO archivo_bloqueo (
                            admin_id, nombre_original, nombre_almacenado, tamano_bytes,
                            hash_sha256, mes, anio, dias_importados)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                        """, Statement.RETURN_GENERATED_KEYS);
                statement.setLong(1, adminId);
                statement.setString(2, nombreOriginal);
                statement.setString(3, nombreAlmacenado);
                statement.setLong(4, tamanoBytes);
                statement.setString(5, hashSha256);
                statement.setInt(6, mes.getMonthValue());
                statement.setInt(7, mes.getYear());
                statement.setInt(8, diasImportados);
                return statement;
            }, keyHolder);
            if (inserted != 1) {
                throw new RepositorioException("No se pudo registrar la plantilla mensual");
            }
            Number id = keyHolder.getKey();
            if (id == null) {
                throw new RepositorioException("La base de datos no devolvió el ID de la plantilla");
            }
            return JsonSafeId.require(id.longValue());
        } catch (DataAccessException e) {
            throw new RepositorioException("No se pudo registrar la plantilla mensual", e);
        }
    }

    public int eliminarDiasBloqueadosDelMes(YearMonth mes) {
        Objects.requireNonNull(mes, "El mes de la plantilla es obligatorio");
        try {
            return jdbcTemplate.update("""
                    DELETE FROM dia_bloqueado
                    WHERE fecha >= ? AND fecha < ?
                    """, mes.atDay(1), mes.plusMonths(1).atDay(1));
        } catch (DataAccessException e) {
            throw new RepositorioException("No se pudieron reemplazar los cierres importados", e);
        }
    }

    public int insertarDiaBloqueadoDesdePlantilla(LocalDate fecha, String motivo, Long archivoId) {
        Objects.requireNonNull(fecha, "La fecha del cierre es obligatoria");
        JsonSafeId.require(Objects.requireNonNull(archivoId, "La plantilla es obligatoria"));
        try {
            return jdbcTemplate.update("""
                    INSERT INTO dia_bloqueado (fecha, motivo, archivo_id)
                    VALUES (?, ?, ?)
                    """, fecha, motivo, archivoId);
        } catch (DataAccessException e) {
            throw new RepositorioException("No se pudo crear el día bloqueado desde la plantilla", e);
        }
    }

    public int eliminarDiaBloqueado(LocalDate fecha) {
        Objects.requireNonNull(fecha, "La fecha del cierre es obligatoria");
        try {
            return jdbcTemplate.update("DELETE FROM dia_bloqueado WHERE fecha = ?", fecha);
        } catch (DataAccessException e) {
            throw new RepositorioException("No se pudo eliminar el día bloqueado", e);
        }
    }

    public Long insertarBloqueoHorario(
            LocalDate fecha, LocalTime inicio, LocalTime fin, String motivo) {
        Objects.requireNonNull(fecha, "La fecha del bloqueo es obligatoria");
        Objects.requireNonNull(inicio, "La hora inicial es obligatoria");
        Objects.requireNonNull(fin, "La hora final es obligatoria");
        KeyHolder keyHolder = new GeneratedKeyHolder();
        try {
            int inserted = jdbcTemplate.update(connection -> {
                PreparedStatement statement = connection.prepareStatement("""
                        INSERT INTO bloqueo_horario (fecha, hora_inicio, hora_fin, motivo)
                        VALUES (?, ?, ?, ?)
                        """, Statement.RETURN_GENERATED_KEYS);
                statement.setObject(1, fecha);
                statement.setObject(2, inicio);
                statement.setObject(3, fin);
                statement.setString(4, motivo);
                return statement;
            }, keyHolder);
            if (inserted != 1) {
                throw new RepositorioException("No se pudo crear el bloqueo horario");
            }
            Number id = keyHolder.getKey();
            if (id == null) {
                throw new RepositorioException("La base de datos no devolvió el ID del bloqueo horario");
            }
            return JsonSafeId.require(id.longValue());
        } catch (DataAccessException e) {
            throw new RepositorioException("No se pudo crear el bloqueo horario", e);
        }
    }

    public int eliminarBloqueoHorario(Long id) {
        Objects.requireNonNull(id, "El ID del bloqueo es obligatorio");
        JsonSafeId.require(id);
        try {
            return jdbcTemplate.update("DELETE FROM bloqueo_horario WHERE id = ?", id);
        } catch (DataAccessException e) {
            throw new RepositorioException("No se pudo eliminar el bloqueo horario", e);
        }
    }

    private static BloqueoHorario mapearBloqueo(ResultSet result, int rowNum) throws SQLException {
        return new BloqueoHorario(
                JsonSafeId.require(result.getLong("id")),
                result.getObject("fecha", LocalDate.class),
                result.getObject("hora_inicio", LocalTime.class),
                result.getObject("hora_fin", LocalTime.class),
                result.getString("motivo"));
    }

    public record DiaBloqueado(LocalDate fecha, String motivo) {
    }

    public record BloqueoHorario(
            Long id,
            LocalDate fecha,
            LocalTime horaInicio,
            LocalTime horaFin,
            String motivo) {
    }
}
