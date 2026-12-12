package es.hair.backend.citas;

import java.time.LocalDateTime;

public record CitaCanceladaEvent(
        Long citaId,
        Long usuarioId,
        LocalDateTime inicio,
        String motivo) {
}
