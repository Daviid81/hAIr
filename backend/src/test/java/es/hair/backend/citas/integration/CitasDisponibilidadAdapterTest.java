package es.hair.backend.citas.integration;

import es.hair.backend.citas.CitasService;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CitasDisponibilidadAdapterTest {

    @Test
    void delegaLaDisponibilidadAlServicioProductivoDeAgenda() {
        CitasService citasService = mock(CitasService.class);
        CitasDisponibilidadAdapter adapter = new CitasDisponibilidadAdapter(citasService);
        LocalDate fecha = LocalDate.of(2030, 6, 10);
        when(citasService.huecosDisponibles(fecha)).thenReturn(List.of(LocalTime.of(10, 0)));

        assertTrue(adapter.estaDisponible(fecha.atTime(10, 0)));
        assertFalse(adapter.estaDisponible(fecha.atTime(10, 40)));
    }
}
