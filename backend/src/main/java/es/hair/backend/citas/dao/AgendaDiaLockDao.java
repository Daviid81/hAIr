package es.hair.backend.citas.dao;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDate;
import java.util.Collection;
import java.util.Objects;

@Repository
public class AgendaDiaLockDao {

    private final JdbcTemplate jdbcTemplate;

    public AgendaDiaLockDao(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void bloquearFechas(Collection<LocalDate> fechas) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Los bloqueos de agenda requieren una transacción Spring activa");
        }
        fechas.stream()
                .map(fecha -> Objects.requireNonNull(fecha, "La fecha de agenda es obligatoria"))
                .distinct()
                .sorted()
                .forEach(fecha -> bloquearFecha(fecha));
    }

    private void bloquearFecha(LocalDate fecha) {
        jdbcTemplate.update("""
                INSERT INTO agenda_dia_lock (fecha)
                VALUES (?)
                ON DUPLICATE KEY UPDATE fecha = VALUES(fecha)
                """, fecha);
        jdbcTemplate.queryForObject(
                "SELECT fecha FROM agenda_dia_lock WHERE fecha = ? FOR UPDATE",
                (result, rowNum) -> result.getObject(1, LocalDate.class),
                fecha);
    }
}
