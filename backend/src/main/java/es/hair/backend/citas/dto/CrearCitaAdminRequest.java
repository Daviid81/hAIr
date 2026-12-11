package es.hair.backend.citas.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Max;

import java.time.LocalDate;
import java.time.LocalTime;

public record CrearCitaAdminRequest(
        @NotNull
        @Positive
        @Max(9_007_199_254_740_991L)
        Long usuarioId,
        @NotNull
        @JsonFormat(pattern = "yyyy-MM-dd")
        LocalDate fecha,
        @NotNull
        @JsonFormat(pattern = "HH:mm")
        LocalTime horaInicio
) {
}
