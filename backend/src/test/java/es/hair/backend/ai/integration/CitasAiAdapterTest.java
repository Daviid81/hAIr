package es.hair.backend.ai.integration;

import es.hair.backend.ai.port.CitaResumen;
import es.hair.backend.citas.CitasDtos.CitaResponse;
import es.hair.backend.citas.CitasDtos.MisCitasResponse;
import es.hair.backend.citas.CitasService;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CitasAiAdapterTest {

    private static final ZoneId ZONA = ZoneId.of("Europe/Madrid");

    @Test
    void obtieneSoloLosDatosDelUsuarioAutenticadoIncluyendoElHistorial() {
        CitasService servicio = mock(CitasService.class);
        CitasAiAdapter adapter = new CitasAiAdapter(servicio);
        CitaResponse actual = cita(31L, LocalDateTime.of(2030, 6, 10, 10, 0), "CONFIRMADA", true);
        CitaResponse cancelada = cita(30L, LocalDateTime.of(2030, 5, 10, 11, 0), "CANCELADA", false);
        when(servicio.misCitas(7L)).thenReturn(new MisCitasResponse(actual, List.of(cancelada)));

        assertEquals(List.of(
                new CitaResumen(
                        31L, actual.inicio().toLocalDateTime(), "CONFIRMADA", true,
                        actual.limiteCancelacion().toLocalDateTime()),
                new CitaResumen(
                        30L, cancelada.inicio().toLocalDateTime(), "CANCELADA", false,
                        cancelada.limiteCancelacion().toLocalDateTime())
        ), adapter.citasDelUsuario(7L));
        verify(servicio).misCitas(7L);
    }

    @Test
    void consultaDisponibilidadRealDeLaAgenda() {
        CitasService servicio = mock(CitasService.class);
        CitasAiAdapter adapter = new CitasAiAdapter(servicio);
        LocalDate fecha = LocalDate.of(2030, 6, 10);
        when(servicio.huecosDisponibles(fecha)).thenReturn(List.of(LocalTime.of(10, 0)));

        assertEquals(List.of(fecha.atTime(10, 0)), adapter.huecosLibres(fecha));
    }

    private CitaResponse cita(Long id, LocalDateTime inicio, String estado, boolean cancelable) {
        OffsetDateTime inicioMadrid = inicio.atZone(ZONA).toOffsetDateTime();
        return new CitaResponse(
                id,
                inicioMadrid,
                inicioMadrid.plusMinutes(40),
                estado,
                cancelable,
                inicio.minusDays(2).atZone(ZONA).toOffsetDateTime());
    }
}
