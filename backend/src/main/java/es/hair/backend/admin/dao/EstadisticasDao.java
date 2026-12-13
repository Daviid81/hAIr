package es.hair.backend.admin.dao;

import es.hair.backend.auth.exception.RepositorioException;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

@Repository
public class EstadisticasDao {

    private final JdbcTemplate jdbcTemplate;

    public EstadisticasDao(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate);
    }

    public long contarCitasConfirmadas(LocalDateTime desde, LocalDateTime hasta) {
        try {
            return Objects.requireNonNull(jdbcTemplate.queryForObject("""
                    SELECT COUNT(*)
                    FROM cita
                    WHERE estado = 'CONFIRMADA' AND inicio >= ? AND inicio < ?
                    """, Long.class, desde, hasta));
        } catch (DataAccessException e) {
            throw new RepositorioException("No se pudieron contar las citas del período", e);
        }
    }

    public long contarUsuarios(LocalDateTime desde, LocalDateTime hasta) {
        try {
            return Objects.requireNonNull(jdbcTemplate.queryForObject("""
                    SELECT COUNT(*)
                    FROM usuario
                    WHERE created_at >= ? AND created_at < ?
                    """, Long.class, desde, hasta));
        } catch (DataAccessException e) {
            throw new RepositorioException("No se pudieron contar los usuarios del período", e);
        }
    }

    public long contarUsuariosAntesDe(LocalDateTime instante) {
        try {
            return Objects.requireNonNull(jdbcTemplate.queryForObject("""
                    SELECT COUNT(*)
                    FROM usuario
                    WHERE created_at < ?
                    """, Long.class, instante));
        } catch (DataAccessException e) {
            throw new RepositorioException("No se pudieron contar los usuarios anteriores al período", e);
        }
    }

    public Map<YearMonth, Long> contarCitasCompletadasPorMes(LocalDateTime desde, LocalDateTime hasta) {
        try {
            return Map.copyOf(jdbcTemplate.query("""
                    SELECT DATE_FORMAT(inicio, '%Y-%m') AS mes, COUNT(*) AS cantidad
                    FROM cita
                    WHERE estado = 'CONFIRMADA'
                      AND inicio >= ? AND inicio < ?
                    GROUP BY DATE_FORMAT(inicio, '%Y-%m')
                    ORDER BY mes
                    """, (result, rowNum) -> Map.entry(
                    YearMonth.parse(result.getString("mes")),
                    result.getLong("cantidad")), desde, hasta)
                    .stream()
                    .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue)));
        } catch (DataAccessException e) {
            throw new RepositorioException("No se pudieron consultar las citas completadas", e);
        }
    }
}
