package es.hair.backend.ai.port;

import java.time.LocalDateTime;

public record CitaResumen(Long id, LocalDateTime inicio, String estado,
                          boolean cancelable, LocalDateTime limiteCancelacion) {
}
