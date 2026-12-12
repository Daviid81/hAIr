package es.hair.backend.ai.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import es.hair.backend.ai.AiTool;
import es.hair.backend.ai.ToolContext;
import es.hair.backend.ai.dto.ConfirmacionDto;
import es.hair.backend.ai.port.CitaResumen;
import es.hair.backend.ai.port.CitasPort;
import es.hair.backend.ai.port.DisponibilidadPort;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Objects;

@Component
public class ProponerReservaTool implements AiTool {

    private static final ZoneId ZONA = ZoneId.of("Europe/Madrid");
    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter RESUMEN =
            DateTimeFormatter.ofPattern("EEEE d 'de' MMMM 'a las' HH:mm", java.util.Locale.forLanguageTag("es-ES"));

    private final ObjectMapper mapper;
    private final CitasPort citas;
    private final DisponibilidadPort disponibilidad;

    public ProponerReservaTool(ObjectMapper mapper, CitasPort citas, DisponibilidadPort disponibilidad) {
        this.mapper = Objects.requireNonNull(mapper);
        this.citas = Objects.requireNonNull(citas);
        this.disponibilidad = Objects.requireNonNull(disponibilidad);
    }

    @Override
    public String name() {
        return "proponer_reserva";
    }

    @Override
    public String declarationJson() {
        return """
            {
              "name": "proponer_reserva",
              "description": "Prepara una reserva para que el cliente la confirme explícitamente. Comprueba que la fecha y hora exactas siguen libres. Nunca crea la cita.",
              "parameters": {
                "type": "object",
                "properties": {
                  "fecha": {"type": "string", "description": "Fecha disponible en formato YYYY-MM-DD"},
                  "hora": {"type": "string", "description": "Hora exacta disponible en formato HH:mm"}
                },
                "required": ["fecha", "hora"]
              }
            }
            """;
    }

    @Override
    public ObjectNode execute(JsonNode args, ToolContext ctx) {
        LocalDate fecha;
        LocalTime hora;
        try {
            fecha = LocalDate.parse(args.path("fecha").asText(""));
            hora = LocalTime.parse(args.path("hora").asText(""));
        } catch (DateTimeParseException e) {
            return error("fecha_hora_invalida");
        }
        if (hora.getSecond() != 0 || hora.getNano() != 0) {
            return error("hora_invalida");
        }

        LocalDateTime inicio = fecha.atTime(hora);
        CitaResumen futura = citas.citasDelUsuario(ctx.usuarioId()).stream()
                .filter(cita -> "CONFIRMADA".equals(cita.estado()))
                .filter(cita -> cita.inicio().isAfter(LocalDateTime.now(ZONA)))
                .findFirst()
                .orElse(null);
        if (futura != null) {
            return mapper.createObjectNode()
                    .put("error", "ya_tienes_una_cita_futura")
                    .put("inicio", futura.inicio().toString());
        }
        if (!disponibilidad.huecosLibres(fecha).contains(inicio)) {
            return error("hueco_no_disponible");
        }

        String horaNormalizada = hora.format(HORA);
        String fechaHora = fecha + "T" + horaNormalizada;
        String resumen = "Reservar el " + inicio.format(RESUMEN) + " (40 minutos).";
        ctx.setConfirmacion(new ConfirmacionDto(fechaHora, "RESERVA", resumen));
        return mapper.createObjectNode()
                .put("requiereConfirmacion", true)
                .put("fecha", fecha.toString())
                .put("hora", horaNormalizada)
                .put("resumen", resumen);
    }

    private ObjectNode error(String codigo) {
        return mapper.createObjectNode().put("error", codigo);
    }
}
