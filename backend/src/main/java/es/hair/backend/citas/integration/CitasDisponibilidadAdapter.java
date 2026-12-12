package es.hair.backend.citas.integration;

import es.hair.backend.citas.CitasService;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.Objects;

@Component
public class CitasDisponibilidadAdapter implements DisponibilidadConsulta {

    private final CitasService citasService;

    public CitasDisponibilidadAdapter(CitasService citasService) {
        this.citasService = Objects.requireNonNull(citasService);
    }

    @Override
    public boolean estaDisponible(LocalDateTime inicio) {
        Objects.requireNonNull(inicio, "El inicio de la cita es obligatorio");
        return citasService.huecosDisponibles(inicio.toLocalDate()).contains(inicio.toLocalTime());
    }
}
