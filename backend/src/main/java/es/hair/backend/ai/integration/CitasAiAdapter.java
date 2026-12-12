package es.hair.backend.ai.integration;

import es.hair.backend.ai.port.CitaResumen;
import es.hair.backend.ai.port.CitasPort;
import es.hair.backend.ai.port.DisponibilidadPort;
import es.hair.backend.citas.CitasDtos.CitaResponse;
import es.hair.backend.citas.CitasService;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

@Component
@Profile("!ia-stub")
public class CitasAiAdapter implements CitasPort, DisponibilidadPort {

    private final CitasService citas;

    public CitasAiAdapter(CitasService citas) {
        this.citas = Objects.requireNonNull(citas);
    }

    @Override
    public List<CitaResumen> citasDelUsuario(long usuarioId) {
        var resultado = citas.misCitas(usuarioId);
        List<CitaResponse> citasUsuario = new ArrayList<>();
        if (resultado.actual() != null) {
            citasUsuario.add(resultado.actual());
        }
        citasUsuario.addAll(resultado.historial());

        return citasUsuario.stream()
                .map(cita -> new CitaResumen(
                        cita.id(),
                        cita.inicio().toLocalDateTime(),
                        cita.estado(),
                        cita.cancelable(),
                        cita.limiteCancelacion().toLocalDateTime()))
                .toList();
    }

    @Override
    public List<LocalDateTime> huecosLibres(LocalDate fecha) {
        return citas.huecosDisponibles(fecha).stream()
                .map(fecha::atTime)
                .toList();
    }
}
