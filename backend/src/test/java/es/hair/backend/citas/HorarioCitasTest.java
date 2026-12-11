package es.hair.backend.citas;

import es.hair.backend.citas.CitasDao.BloqueoHorario;
import es.hair.backend.citas.CitasDao.IntervaloCita;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class HorarioCitasTest {

    private static final LocalDate FECHA = LocalDate.of(2030, 6, 12);

    @Test
    void generaLosOnceHuecosDiariosDeCuarentaMinutos() {
        List<LocalTime> huecos = HorarioCitas.huecosDisponibles(
                FECHA, FECHA.atTime(9, 0), List.of(), List.of());

        assertEquals(List.of(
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
                LocalTime.of(18, 50)), huecos);
    }

    @Test
    void excluyeHuecosPasadosSolapesConfirmadosYBloqueosParciales() {
        List<LocalTime> huecos = HorarioCitas.huecosDisponibles(
                FECHA,
                FECHA.atTime(11, 0),
                List.of(new IntervaloCita(FECHA.atTime(12, 10), FECHA.atTime(12, 50))),
                List.of(new BloqueoHorario(FECHA, LocalTime.of(15, 40), LocalTime.of(16, 0))));

        assertFalse(huecos.contains(LocalTime.of(10, 0)));
        assertFalse(huecos.contains(LocalTime.of(10, 40)));
        assertFalse(huecos.contains(LocalTime.of(12, 0)));
        assertFalse(huecos.contains(LocalTime.of(12, 40)));
        assertFalse(huecos.contains(LocalTime.of(15, 30)));
        assertEquals(6, huecos.size());
    }
}
