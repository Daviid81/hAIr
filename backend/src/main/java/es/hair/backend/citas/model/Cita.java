package es.hair.backend.citas.model;

import java.time.LocalDateTime;

public record Cita(
        Long id,
        Long usuarioId,
        LocalDateTime inicio,
        LocalDateTime fin,
        EstadoCita estado,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}
