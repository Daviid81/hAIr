package es.hair.backend.citas.exception;

import java.time.OffsetDateTime;
import java.util.Objects;

public class CitaFuturaExistenteException extends RuntimeException {

    private final Long citaId;
    private final OffsetDateTime inicio;

    public CitaFuturaExistenteException(Long citaId, OffsetDateTime inicio) {
        super("El cliente ya tiene una cita futura confirmada.");
        this.citaId = Objects.requireNonNull(citaId);
        this.inicio = Objects.requireNonNull(inicio);
    }

    public Long citaId() {
        return citaId;
    }

    public OffsetDateTime inicio() {
        return inicio;
    }
}
