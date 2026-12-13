package es.hair.backend.ai.tools;

import com.fasterxml.jackson.databind.ObjectMapper;
import es.hair.backend.ai.ToolContext;
import es.hair.backend.ai.dto.ConfirmacionDto;
import es.hair.backend.ai.port.CitaResumen;
import es.hair.backend.ai.port.CitasPort;
import es.hair.backend.ai.port.DisponibilidadPort;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PropuestaCitasToolsTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void preparaReservaSoloCuandoElHuecoEstaLibre() {
        CitasPort citas = mock(CitasPort.class);
        DisponibilidadPort disponibilidad = mock(DisponibilidadPort.class);
        ProponerReservaTool tool = new ProponerReservaTool(mapper, citas, disponibilidad);
        ToolContext contexto = new ToolContext(7L);
        LocalDate fecha = LocalDate.of(2030, 6, 10);
        when(citas.citasDelUsuario(7L)).thenReturn(List.of());
        when(disponibilidad.huecosLibres(fecha)).thenReturn(List.of(fecha.atTime(10, 40)));

        var resultado = tool.execute(mapper.createObjectNode()
                .put("fecha", fecha.toString())
                .put("hora", "10:40"), contexto);

        assertTrue(resultado.path("requiereConfirmacion").asBoolean());
        assertEquals(new ConfirmacionDto("2030-06-10T10:40", "RESERVA",
                "Reservar el lunes 10 de junio a las 10:40 (40 minutos)."), contexto.confirmacion());
        verify(disponibilidad).huecosLibres(fecha);
    }

    @Test
    void noProponeReservaSiElHuecoNoEstaDisponible() {
        CitasPort citas = mock(CitasPort.class);
        DisponibilidadPort disponibilidad = mock(DisponibilidadPort.class);
        ProponerReservaTool tool = new ProponerReservaTool(mapper, citas, disponibilidad);
        ToolContext contexto = new ToolContext(7L);
        LocalDate fecha = LocalDate.of(2030, 6, 10);
        when(citas.citasDelUsuario(7L)).thenReturn(List.of());
        when(disponibilidad.huecosLibres(fecha)).thenReturn(List.of());

        var resultado = tool.execute(mapper.createObjectNode()
                .put("fecha", fecha.toString())
                .put("hora", "10:40"), contexto);

        assertEquals("hueco_no_disponible", resultado.path("error").asText());
        assertFalse(resultado.path("requiereConfirmacion").asBoolean());
        assertNull(contexto.confirmacion());
    }

    @Test
    void noProponeUnaReservaSiYaHayUnaCitaFutura() {
        CitasPort citas = mock(CitasPort.class);
        DisponibilidadPort disponibilidad = mock(DisponibilidadPort.class);
        ProponerReservaTool tool = new ProponerReservaTool(mapper, citas, disponibilidad);
        ToolContext contexto = new ToolContext(7L);
        CitaResumen futura = new CitaResumen(
                LocalDateTime.now().plusDays(3),
                "CONFIRMADA",
                true);
        when(citas.citasDelUsuario(7L)).thenReturn(List.of(futura));

        var resultado = tool.execute(mapper.createObjectNode()
                .put("fecha", "2030-06-10")
                .put("hora", "10:40"), contexto);

        assertEquals("ya_tienes_una_cita_futura", resultado.path("error").asText());
        assertNull(contexto.confirmacion());
        verify(disponibilidad, never()).huecosLibres(LocalDate.of(2030, 6, 10));
    }

    @Test
    void soloPreparaLaCancelacionDeUnaCitaPropiaCancelable() {
        CitasPort citas = mock(CitasPort.class);
        ProponerCancelacionTool tool = new ProponerCancelacionTool(mapper, citas);
        ToolContext contexto = new ToolContext(7L);
        CitaResumen cita = new CitaResumen(
                LocalDateTime.of(2030, 6, 10, 10, 40),
                "CONFIRMADA",
                true);
        when(citas.citasDelUsuario(7L)).thenReturn(List.of(cita));

        var resultado = tool.execute(mapper.createObjectNode()
                .put("fecha", "2030-06-10")
                .put("hora", "10:40"), contexto);

        assertTrue(resultado.path("requiereConfirmacion").asBoolean());
        assertEquals("2030-06-10T10:40", contexto.confirmacion().id());
        assertEquals("CANCELACION", contexto.confirmacion().tipo());
        assertFalse(resultado.has("citaId"));
        verify(citas).citasDelUsuario(7L);
    }

    @Test
    void noPermiteProponerLaCancelacionDeUnaCitaAjena() {
        CitasPort citas = mock(CitasPort.class);
        ProponerCancelacionTool tool = new ProponerCancelacionTool(mapper, citas);
        ToolContext contexto = new ToolContext(7L);
        when(citas.citasDelUsuario(7L)).thenReturn(List.of());

        var resultado = tool.execute(mapper.createObjectNode()
                .put("fecha", "2030-06-10")
                .put("hora", "10:40"), contexto);

        assertEquals("cita_no_encontrada", resultado.path("error").asText());
        assertNull(contexto.confirmacion());
    }

    @Test
    void misCitasNoExponeIdentificadoresInternosAlModelo() {
        CitasPort citas = mock(CitasPort.class);
        MisCitasTool tool = new MisCitasTool(mapper, citas);
        when(citas.citasDelUsuario(7L)).thenReturn(List.of(new CitaResumen(
                LocalDateTime.of(2030, 6, 10, 10, 40),
                "CONFIRMADA",
                true)));

        var resultado = tool.execute(mapper.createObjectNode(), new ToolContext(7L));

        assertTrue(resultado.path("citas").get(0).has("inicio"));
        assertFalse(resultado.path("citas").get(0).has("id"));
        assertFalse(resultado.path("citas").get(0).has("limiteCancelacion"));
    }
}
