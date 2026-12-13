package es.hair.backend.admin.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record EstadisticasAdminResponse(
        BigDecimal ingresosEstimadosPeriodo,
        long citasConfirmadasPeriodo,
        ComparativaUsuarios usuariosPeriodo,
        List<CitasCompletadasMes> citasCompletadasUltimos12Meses) {

    public record ComparativaUsuarios(
            long anteriores,
            long nuevos,
            LocalDate inicio,
            LocalDate fin) {
    }

    public record CitasCompletadasMes(String mes, long cantidad) {
    }
}
