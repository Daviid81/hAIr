package es.hair.backend.citas;

import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.List;

public final class CitasDtos {

    private CitasDtos() {
    }

    public record ReservaRequest(@NotNull LocalDate fecha, @NotNull LocalTime hora) {
    }

    public record CitaResponse(long id, OffsetDateTime inicio, OffsetDateTime fin,
                               String estado, boolean cancelable, OffsetDateTime limiteCancelacion) {
    }

    public record MisCitasResponse(CitaResponse actual, List<CitaResponse> historial) {
    }
}
