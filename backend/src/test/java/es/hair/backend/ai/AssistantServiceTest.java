package es.hair.backend.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import es.hair.backend.ai.dto.MensajeDto;
import es.hair.backend.ai.port.CitaResumen;
import es.hair.backend.ai.port.CitasPort;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AssistantServiceTest {

    @Test
    void bloqueaLaReservaAntesDeLlamarAlProveedorSiYaHayUnaCitaFutura() {
        GeminiClient gemini = mock(GeminiClient.class);
        ToolRegistry tools = mock(ToolRegistry.class);
        CitasPort citas = mock(CitasPort.class);
        AssistantService servicio = new AssistantService(gemini, tools, new ObjectMapper(), citas);
        when(citas.citasDelUsuario(7L)).thenReturn(List.of(new CitaResumen(
                LocalDateTime.now().plusDays(3).withSecond(0).withNano(0),
                "CONFIRMADA",
                true)));

        var resultado = servicio.responder(7L, List.of(
                new MensajeDto("USER", "Quiero reservar una cita nueva, ¿qué horas hay?")));

        assertTrue(resultado.respuesta().contains("Ya tienes una cita reservada"));
        verify(gemini, never()).generate(anyString(), any(), any());
    }
}
