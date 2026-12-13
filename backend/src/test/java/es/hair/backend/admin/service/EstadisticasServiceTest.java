package es.hair.backend.admin.service;

import es.hair.backend.admin.dao.EstadisticasDao;
import es.hair.backend.citas.CitasException;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verifyNoInteractions;

class EstadisticasServiceTest {

    @Test
    void calculaIngresosYCompletaLosDoceMesesDelGrafico() {
        EstadisticasDao dao = mock(EstadisticasDao.class);
        Clock clock = Clock.fixed(
                Instant.parse("2026-06-15T10:00:00Z"),
                ZoneId.of("Europe/Madrid"));
        EstadisticasService servicio = new EstadisticasService(dao, clock);
        when(dao.contarCitasConfirmadas(any(), any())).thenReturn(3L);
        when(dao.contarUsuariosAntesDe(any())).thenReturn(10L);
        when(dao.contarUsuarios(any(), any())).thenReturn(2L);
        when(dao.contarCitasCompletadasPorMes(any(), any()))
                .thenReturn(Map.of(YearMonth.of(2026, 6), 4L));

        var resultado = servicio.consultar("mes");

        assertEquals("21.00", resultado.ingresosEstimadosPeriodo().toPlainString());
        assertEquals(3L, resultado.citasConfirmadasPeriodo());
        assertEquals(10L, resultado.usuariosPeriodo().anteriores());
        assertEquals(2L, resultado.usuariosPeriodo().nuevos());
        assertEquals(12, resultado.citasCompletadasUltimos12Meses().size());
        assertEquals("2025-07", resultado.citasCompletadasUltimos12Meses().getFirst().mes());
        assertEquals(4L, resultado.citasCompletadasUltimos12Meses().getLast().cantidad());
    }

    @Test
    void rechazaPeriodosNoSoportadosAntesDeConsultarLaBaseDeDatos() {
        EstadisticasDao dao = mock(EstadisticasDao.class);
        EstadisticasService servicio = new EstadisticasService(
                dao,
                Clock.fixed(Instant.parse("2026-06-15T10:00:00Z"), ZoneId.of("Europe/Madrid")));

        assertThrows(CitasException.class, () -> servicio.consultar("semana"));
        verifyNoInteractions(dao);
    }

    @Test
    void comparaLosUltimosTresMesesConLosTresMesesAnteriores() {
        EstadisticasDao dao = mock(EstadisticasDao.class);
        EstadisticasService servicio = new EstadisticasService(
                dao,
                Clock.fixed(Instant.parse("2026-06-15T10:00:00Z"), ZoneId.of("Europe/Madrid")));
        when(dao.contarCitasConfirmadas(any(), any())).thenReturn(12L);

        var resultado = servicio.consultar("trimestre");

        assertEquals("84.00", resultado.ingresosEstimadosPeriodo().toPlainString());
        assertEquals(12L, resultado.citasConfirmadasPeriodo());
        assertEquals(java.time.LocalDate.of(2026, 4, 1), resultado.usuariosPeriodo().inicio());
        assertEquals(java.time.LocalDate.of(2026, 6, 30), resultado.usuariosPeriodo().fin());
        verify(dao).contarUsuariosAntesDe(eq(java.time.LocalDate.of(2026, 4, 1).atStartOfDay()));
        verify(dao).contarUsuarios(
                eq(java.time.LocalDate.of(2026, 4, 1).atStartOfDay()),
                eq(java.time.LocalDate.of(2026, 7, 1).atStartOfDay()));
        verify(dao).contarCitasConfirmadas(
                eq(java.time.LocalDate.of(2026, 4, 1).atStartOfDay()),
                eq(java.time.LocalDate.of(2026, 7, 1).atStartOfDay()));
    }
}
