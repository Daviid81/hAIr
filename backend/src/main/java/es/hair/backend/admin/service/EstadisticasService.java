package es.hair.backend.admin.service;

import es.hair.backend.admin.dao.EstadisticasDao;
import es.hair.backend.admin.dto.EstadisticasAdminResponse;
import es.hair.backend.citas.CitasException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Service
public class EstadisticasService {

    private static final ZoneId ZONA = ZoneId.of("Europe/Madrid");
    private static final BigDecimal PRECIO_CITA = new BigDecimal("7.00");

    private final EstadisticasDao estadisticas;
    private final Clock clock;

    public EstadisticasService(EstadisticasDao estadisticas, Clock clock) {
        this.estadisticas = Objects.requireNonNull(estadisticas);
        this.clock = Objects.requireNonNull(clock);
    }

    @Transactional(readOnly = true)
    public EstadisticasAdminResponse consultar(String periodo) {
        LocalDateTime ahora = LocalDateTime.now(clock).withNano(0);
        YearMonth mesActual = YearMonth.from(ahora);
        LocalDate inicioPeriodo = inicioPeriodo(periodo, mesActual);
        LocalDate finPeriodo = finPeriodo(periodo, mesActual);
        LocalDateTime inicio = inicioPeriodo.atStartOfDay();
        LocalDateTime fin = finPeriodo.plusDays(1).atStartOfDay();
        long citasPeriodo = estadisticas.contarCitasConfirmadas(inicio, fin);

        var comparativa = new EstadisticasAdminResponse.ComparativaUsuarios(
                estadisticas.contarUsuariosAntesDe(inicio),
                estadisticas.contarUsuarios(inicio, fin),
                inicioPeriodo,
                finPeriodo);

        YearMonth inicioMeses = mesActual.minusMonths(11);
        Map<YearMonth, Long> citasPorMes = estadisticas.contarCitasCompletadasPorMes(
                inicioMeses.atDay(1).atStartOfDay(), ahora);
        List<EstadisticasAdminResponse.CitasCompletadasMes> citasCompletadas =
                java.util.stream.LongStream.range(0, 12)
                        .mapToObj(inicioMeses::plusMonths)
                        .map(mes -> new EstadisticasAdminResponse.CitasCompletadasMes(
                                mes.toString(), citasPorMes.getOrDefault(mes, 0L)))
                        .toList();

        return new EstadisticasAdminResponse(
                PRECIO_CITA.multiply(BigDecimal.valueOf(citasPeriodo)),
                citasPeriodo,
                comparativa,
                citasCompletadas);
    }

    private LocalDate inicioPeriodo(String periodo, YearMonth actual) {
        return switch (periodo) {
            case "mes" -> actual.atDay(1);
            case "trimestre" -> actual.minusMonths(2).atDay(1);
            case "ano" -> LocalDate.of(actual.getYear(), 1, 1);
            default -> throw new CitasException(HttpStatus.BAD_REQUEST, "El período estadístico no es válido.");
        };
    }

    private LocalDate finPeriodo(String periodo, YearMonth actual) {
        return switch (periodo) {
            case "mes", "trimestre" -> actual.atEndOfMonth();
            case "ano" -> LocalDate.of(actual.getYear(), 12, 31);
            default -> throw new CitasException(HttpStatus.BAD_REQUEST, "El período estadístico no es válido.");
        };
    }

}
