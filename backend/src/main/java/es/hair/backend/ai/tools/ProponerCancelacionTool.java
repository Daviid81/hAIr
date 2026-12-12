package es.hair.backend.ai.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import es.hair.backend.ai.AiTool;
import es.hair.backend.ai.ToolContext;
import es.hair.backend.ai.dto.ConfirmacionDto;
import es.hair.backend.ai.port.CitaResumen;
import es.hair.backend.ai.port.CitasPort;
import org.springframework.stereotype.Component;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Objects;
import java.util.Optional;

@Component
public class ProponerCancelacionTool implements AiTool {

    private static final DateTimeFormatter RESUMEN =
            DateTimeFormatter.ofPattern("EEEE d 'de' MMMM 'a las' HH:mm", java.util.Locale.forLanguageTag("es-ES"));

    private final ObjectMapper mapper;
    private final CitasPort citas;

    public ProponerCancelacionTool(ObjectMapper mapper, CitasPort citas) {
        this.mapper = Objects.requireNonNull(mapper);
        this.citas = Objects.requireNonNull(citas);
    }

    @Override
    public String name() {
        return "proponer_cancelacion";
    }

    @Override
    public String declarationJson() {
        return """
            {
              "name": "proponer_cancelacion",
              "description": "Prepara la cancelación de una cita propia CONFIRMADA y cancelable para que el cliente la confirme explícitamente. Nunca cancela la cita.",
              "parameters": {
                "type": "object",
                "properties": {
                  "citaId": {"type": "string", "description": "ID de una cita del cliente devuelto por mis_citas"}
                },
                "required": ["citaId"]
              }
            }
            """;
    }

    @Override
    public ObjectNode execute(JsonNode args, ToolContext ctx) {
        long citaId;
        try {
            citaId = Long.parseLong(args.path("citaId").asText(""));
        } catch (NumberFormatException e) {
            return error("cita_no_encontrada");
        }
        Optional<CitaResumen> cita = citas.citasDelUsuario(ctx.usuarioId()).stream()
                .filter(c -> c.id().longValue() == citaId)
                .findFirst();
        if (cita.isEmpty()) {
            return error("cita_no_encontrada");
        }
        CitaResumen resumenCita = cita.orElseThrow();
        if (!"CONFIRMADA".equals(resumenCita.estado())) {
            return error("cita_no_confirmada");
        }
        if (!resumenCita.cancelable()) {
            return error("plazo_de_cancelacion_finalizado");
        }

        String resumen = "Cancelar la cita del "
                + resumenCita.inicio().atZone(ZoneId.of("Europe/Madrid")).format(RESUMEN) + ".";
        ctx.setConfirmacion(new ConfirmacionDto(Long.toString(citaId), "CANCELACION", resumen));
        return mapper.createObjectNode()
                .put("requiereConfirmacion", true)
                .put("citaId", Long.toString(citaId))
                .put("resumen", resumen);
    }

    private ObjectNode error(String codigo) {
        return mapper.createObjectNode().put("error", codigo);
    }
}
