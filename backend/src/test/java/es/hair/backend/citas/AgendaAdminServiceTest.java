package es.hair.backend.citas;

import es.hair.backend.citas.dto.AgendaAdminDtos.BloquearDiaRequest;
import es.hair.backend.citas.dto.AgendaAdminDtos.BloquearHorarioRequest;
import es.hair.backend.citas.service.CitaService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgendaAdminServiceTest {

    private AgendaAdminDao agendaDao;
    private AgendaDiaLockDao agendaDiaLockDao;
    private CitaService citaService;
    private AgendaAdminService servicio;

    @BeforeEach
    void prepararServicio() {
        agendaDao = mock(AgendaAdminDao.class);
        agendaDiaLockDao = mock(AgendaDiaLockDao.class);
        citaService = mock(CitaService.class);
        servicio = new AgendaAdminService(agendaDao, agendaDiaLockDao, citaService);
    }

    @Test
    void bloquearDiaSerializaElDiaYCancelaCitasEnUnaOperacion() {
        LocalDate fecha = LocalDate.of(2030, 6, 10);
        when(agendaDao.insertarDiaBloqueado(fecha, "Cierre")).thenReturn(1);
        when(citaService.cancelarPorBloqueo(
                fecha.atStartOfDay(), fecha.plusDays(1).atStartOfDay()))
                .thenReturn(List.of(
                        new CitaService.CitaAdminCancelacion(
                                11L, 7L, fecha.atTime(10, 0), fecha.atTime(10, 40))));

        var resultado = servicio.bloquearDia(new BloquearDiaRequest(fecha, " Cierre "));

        assertEquals(1, resultado.citasCanceladas());
        assertEquals("Cierre", resultado.motivo());
        var orden = inOrder(agendaDiaLockDao, agendaDao, citaService);
        orden.verify(agendaDiaLockDao).bloquearFechas(List.of(fecha));
        orden.verify(agendaDao).insertarDiaBloqueado(fecha, "Cierre");
        orden.verify(citaService).cancelarPorBloqueo(
                fecha.atStartOfDay(), fecha.plusDays(1).atStartOfDay());
    }

    @Test
    void diaDuplicadoSeConvierteEnConflictoSinCancelarCitas() {
        LocalDate fecha = LocalDate.of(2030, 6, 10);
        when(agendaDao.insertarDiaBloqueado(fecha, null))
                .thenThrow(new DuplicateKeyException("duplicate"));

        CitasException error = assertThrows(CitasException.class,
                () -> servicio.bloquearDia(new BloquearDiaRequest(fecha, null)));

        assertEquals(org.springframework.http.HttpStatus.CONFLICT, error.status());
        verify(citaService, never()).cancelarPorBloqueo(
                fecha.atStartOfDay(), fecha.plusDays(1).atStartOfDay());
    }

    @Test
    void bloqueoHorarioInvalidoSeRechazaAntesDeTocarLaBase() {
        LocalDate fecha = LocalDate.of(2030, 6, 10);

        assertThrows(CitasException.class, () -> servicio.bloquearHorario(
                new BloquearHorarioRequest(
                        fecha, LocalTime.of(11, 0), LocalTime.of(10, 0), null)));

        verify(agendaDao, never()).insertarBloqueoHorario(
                fecha, LocalTime.of(11, 0), LocalTime.of(10, 0), null);
    }

    @Test
    void bloqueoHorarioDetectaSolapamientosYNoCancelaDosVeces() {
        LocalDate fecha = LocalDate.of(2030, 6, 10);
        when(agendaDao.buscarBloqueosHorario(fecha, fecha)).thenReturn(List.of(
                new AgendaAdminDao.BloqueoHorario(
                        20L, fecha, LocalTime.of(10, 0), LocalTime.of(10, 40), "Anterior")));

        assertThrows(CitasException.class, () -> servicio.bloquearHorario(
                new BloquearHorarioRequest(
                        fecha, LocalTime.of(10, 30), LocalTime.of(11, 0), null)));

        verify(citaService, never()).cancelarPorBloqueo(
                fecha.atTime(10, 30), fecha.atTime(11, 0));
    }

    @Test
    void bloqueoHorarioCancelaSolapamientosAntesDeInsertarElBloqueo() {
        LocalDate fecha = LocalDate.of(2030, 6, 10);
        LocalTime horaInicio = LocalTime.of(10, 0);
        LocalTime horaFin = LocalTime.of(10, 40);
        when(agendaDao.buscarBloqueosHorario(fecha, fecha)).thenReturn(List.of());
        when(citaService.cancelarPorBloqueo(
                fecha.atTime(horaInicio), fecha.atTime(horaFin))).thenReturn(List.of());
        when(agendaDao.insertarBloqueoHorario(fecha, horaInicio, horaFin, "Pausa"))
                .thenReturn(99L);

        var resultado = servicio.bloquearHorario(
                new BloquearHorarioRequest(fecha, horaInicio, horaFin, " Pausa "));

        assertEquals(99L, resultado.id());
        assertEquals(0, resultado.citasCanceladas());
        var orden = inOrder(agendaDiaLockDao, agendaDao, citaService);
        orden.verify(agendaDiaLockDao).bloquearFechas(List.of(fecha));
        orden.verify(agendaDao).buscarBloqueosHorario(fecha, fecha);
        orden.verify(citaService).cancelarPorBloqueo(
                fecha.atTime(horaInicio), fecha.atTime(horaFin));
        orden.verify(agendaDao).insertarBloqueoHorario(fecha, horaInicio, horaFin, "Pausa");
    }
}
