package es.hair.backend.citas;

import es.hair.backend.citas.dao.AgendaDiaLockDao;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AgendaDiaLockDaoTest {

    private final JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
    private final AgendaDiaLockDao dao = new AgendaDiaLockDao(jdbcTemplate);

    @AfterEach
    void limpiarEstadoTransaccional() {
        TransactionSynchronizationManager.clear();
    }

    @Test
    void exigeUnaTransaccionSpringActiva() {
        assertThrows(IllegalStateException.class, () -> dao.bloquearFechas(List.of(LocalDate.now())));
    }

    @Test
    void bloqueaFechasEnOrdenAscendenteYEliminaDuplicados() {
        LocalDate primera = LocalDate.of(2030, 6, 10);
        LocalDate segunda = LocalDate.of(2030, 6, 11);
        TransactionSynchronizationManager.setActualTransactionActive(true);
        when(jdbcTemplate.queryForObject(anyString(), any(RowMapper.class), any(LocalDate.class)))
                .thenAnswer(invocation -> invocation.getArgument(2));

        dao.bloquearFechas(List.of(segunda, primera, primera));

        var orden = inOrder(jdbcTemplate);
        orden.verify(jdbcTemplate).update(anyString(), eq(primera));
        orden.verify(jdbcTemplate).queryForObject(anyString(), any(RowMapper.class), eq(primera));
        orden.verify(jdbcTemplate).update(anyString(), eq(segunda));
        orden.verify(jdbcTemplate).queryForObject(anyString(), any(RowMapper.class), eq(segunda));
    }
}
