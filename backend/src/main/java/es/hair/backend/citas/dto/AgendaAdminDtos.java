package es.hair.backend.citas.dto;

import es.hair.backend.citas.dao.AgendaAdminDao;
import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

public final class AgendaAdminDtos {

    private AgendaAdminDtos() {
    }

    public record BloquearDiaRequest(
            @NotNull @JsonFormat(pattern = "yyyy-MM-dd") LocalDate fecha,
            @Size(max = 255) String motivo) {
    }

    public record BloquearHorarioRequest(
            @NotNull @JsonFormat(pattern = "yyyy-MM-dd") LocalDate fecha,
            @NotNull @JsonFormat(pattern = "HH:mm") LocalTime horaInicio,
            @NotNull @JsonFormat(pattern = "HH:mm") LocalTime horaFin,
            @Size(max = 255) String motivo) {
    }

    public record CitaCanceladaInfo(
            String nombre,
            String apellidos,
            LocalDate fecha,
            LocalTime hora) {
    }

    public record BloqueoDiaResponse(
            LocalDate fecha,
            String motivo,
            int citasCanceladas,
            List<CitaCanceladaInfo> citasCanceladasDetalle) {
    }

    public record BloqueoHorarioResponse(
            Long id,
            LocalDate fecha,
            LocalTime horaInicio,
            LocalTime horaFin,
            String motivo,
            int citasCanceladas,
            List<CitaCanceladaInfo> citasCanceladasDetalle) {
    }

    public record PlantillaImportacionResponse(
            int mes,
            int anio,
            int diasBloqueados,
            int citasCanceladas,
            List<CitaCanceladaInfo> citasCanceladasDetalle) {
    }

    public record AgendaBloqueosResponse(
            List<AgendaAdminDao.DiaBloqueado> dias,
            List<AgendaAdminDao.BloqueoHorario> horarios) {
    }
}
