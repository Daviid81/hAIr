package es.hair.backend.citas;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

final class HorarioCitas {

    static final int DURACION_MINUTOS = 40;
    private static final List<LocalTime> INICIOS = List.of(
            LocalTime.of(10, 0),
            LocalTime.of(10, 40),
            LocalTime.of(11, 20),
            LocalTime.of(12, 0),
            LocalTime.of(12, 40),
            LocalTime.of(15, 30),
            LocalTime.of(16, 10),
            LocalTime.of(16, 50),
            LocalTime.of(17, 30),
            LocalTime.of(18, 10),
            LocalTime.of(18, 50));

    private HorarioCitas() {
    }

    static List<LocalTime> huecosDisponibles(
            LocalDate fecha,
            LocalDateTime ahora,
            List<CitasDao.IntervaloCita> citas,
            List<CitasDao.BloqueoHorario> bloqueos) {
        return INICIOS.stream()
                .filter(hora -> {
                    LocalDateTime inicio = fecha.atTime(hora);
                    LocalDateTime fin = inicio.plusMinutes(DURACION_MINUTOS);
                    return inicio.isAfter(ahora)
                            && citas.stream().noneMatch(cita ->
                            inicio.isBefore(cita.fin()) && fin.isAfter(cita.inicio()))
                            && bloqueos.stream().noneMatch(bloqueo ->
                            inicio.isBefore(fecha.atTime(bloqueo.fin()))
                                    && fin.isAfter(fecha.atTime(bloqueo.inicio())));
                })
                .toList();
    }
}
