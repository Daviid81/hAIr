package es.hair.backend.ai.port;

import java.time.LocalDateTime;

public record CitaResumen(LocalDateTime inicio, String estado, boolean cancelable) {
}
