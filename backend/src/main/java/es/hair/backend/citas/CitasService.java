package es.hair.backend.citas;

import com.zaxxer.hikari.HikariDataSource;
import es.hair.backend.auth.exception.RepositorioException;
import es.hair.backend.citas.CitasDao.BloqueoHorario;
import es.hair.backend.citas.CitasDao.CitaFila;
import es.hair.backend.citas.CitasDao.IntervaloCita;
import es.hair.backend.citas.CitasDtos.CitaResponse;
import es.hair.backend.citas.CitasDtos.MisCitasResponse;
import es.hair.backend.citas.CitasDtos.ReservaRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class CitasService {

    private static final Logger log = LoggerFactory.getLogger(CitasService.class);
    private static final ZoneId ZONA = ZoneId.of("Europe/Madrid");

    private final HikariDataSource dataSource;
    private final CitasDao citas;
    private final Clock clock;

    public CitasService(HikariDataSource dataSource, CitasDao citas, Clock clock) {
        this.dataSource = dataSource;
        this.citas = citas;
        this.clock = clock;
    }

    public List<LocalDate> fechasDisponibles(YearMonth mes) {
        return conConexion(connection -> {
            LocalDate desde = mes.atDay(1);
            LocalDate hasta = mes.atEndOfMonth();
            Set<LocalDate> bloqueados = citas.buscarDiasBloqueados(connection, desde, hasta);
            List<LocalDate> candidatos = new ArrayList<>();
            boolean necesitaPlantilla = false;
            for (LocalDate fecha = desde; !fecha.isAfter(hasta); fecha = fecha.plusDays(1)) {
                if (bloqueados.contains(fecha)) {
                    continue;
                }
                if (esFinDeSemana(fecha)) {
                    necesitaPlantilla = true;
                } else {
                    candidatos.add(fecha);
                }
            }

            boolean plantillaImportada = necesitaPlantilla && citas.existeArchivoBloqueo(connection, mes);
            if (plantillaImportada) {
                for (LocalDate fecha = desde; !fecha.isAfter(hasta); fecha = fecha.plusDays(1)) {
                    if (esFinDeSemana(fecha) && !bloqueados.contains(fecha)) {
                        candidatos.add(fecha);
                    }
                }
            }
            if (candidatos.isEmpty()) {
                return List.of();
            }

            LocalDate rangoInicio = candidatos.stream().min(LocalDate::compareTo).orElseThrow();
            LocalDate rangoFin = candidatos.stream().max(LocalDate::compareTo).orElseThrow();
            Map<LocalDate, List<BloqueoHorario>> bloqueosHorario =
                    citas.buscarBloqueosHorario(connection, rangoInicio, rangoFin);
            List<IntervaloCita> ocupadas = citas.buscarCitasConfirmadas(
                    connection, rangoInicio.atStartOfDay(), rangoFin.plusDays(1).atStartOfDay());
            LocalDateTime ahora = ahora();
            return candidatos.stream()
                    .filter(fecha -> !huecosDisponibles(
                            fecha, ahora, ocupadas, bloqueosHorario.getOrDefault(fecha, List.of())).isEmpty())
                    .sorted()
                    .toList();
        });
    }

    public List<LocalTime> huecosDisponibles(LocalDate fecha) {
        return conConexion(connection -> huecosDisponibles(connection, fecha, ahora()));
    }

    public MisCitasResponse misCitas(long usuarioId) {
        LocalDateTime ahora = ahora();
        return conConexion(connection -> {
            List<CitaFila> filas = citas.buscarCitasDeUsuario(connection, usuarioId);
            CitaFila actual = filas.stream()
                    .filter(cita -> cita.estado().equals("CONFIRMADA") && cita.inicio().isAfter(ahora))
                    .min(Comparator.comparing(CitaFila::inicio))
                    .orElse(null);
            CitaResponse respuestaActual = actual == null ? null : respuesta(actual, ahora);
            List<CitaResponse> historial = filas.stream()
                    .filter(cita -> actual == null || cita.id() != actual.id())
                    .sorted(Comparator.comparing(CitaFila::inicio).reversed())
                    .map(cita -> respuesta(cita, ahora))
                    .toList();
            return new MisCitasResponse(respuestaActual, historial);
        });
    }

    @Transactional
    public CitaResponse reservar(long usuarioId, ReservaRequest request) {
        LocalDateTime inicio = request.fecha().atTime(request.hora());
        List<String> bloqueos = List.of(
                "hair:reserva:usuario:" + usuarioId,
                "hair:reserva:hueco:" + inicio);
        return enTransaccion(bloqueos, connection -> {
            LocalDateTime ahora = ahora();
            if (!inicio.isAfter(ahora)) {
                throw new CitasException(HttpStatus.BAD_REQUEST, "No se puede reservar un hueco que ya ha pasado.");
            }
            if (citas.existeCitaFuturaConfirmada(connection, usuarioId, ahora)) {
                throw new CitasException(HttpStatus.CONFLICT,
                        "Ya tienes una cita futura confirmada. Cancélala antes de reservar otra.");
            }
            if (!huecosDisponibles(connection, request.fecha(), ahora).contains(request.hora())) {
                throw new CitasException(HttpStatus.CONFLICT,
                        "Ese hueco ya no está disponible. Actualiza el calendario y elige otro.");
            }
            LocalDateTime fin = inicio.plusMinutes(HorarioCitas.DURACION_MINUTOS);
            long id = citas.insertarCita(connection, usuarioId, inicio, fin);
            return respuesta(new CitaFila(id, inicio, fin, "CONFIRMADA"), ahora);
        });
    }

    @Transactional
    public CitaResponse cancelar(long usuarioId, long citaId) {
        return enTransaccion(List.of(), connection -> {
            CitaFila cita = citas.buscarCitaDeUsuario(connection, citaId, usuarioId)
                    .orElseThrow(() -> new CitasException(HttpStatus.NOT_FOUND,
                            "No se encontró una cita con ese identificador para tu cuenta."));
            if (!cita.estado().equals("CONFIRMADA")) {
                throw new CitasException(HttpStatus.CONFLICT, "La cita ya no está confirmada.");
            }

            LocalDateTime ahora = ahora();
            LocalDateTime limite = limiteCancelacion(cita.inicio());
            if (!ahora.isBefore(cita.inicio()) || ahora.isAfter(limite)) {
                throw new CitasException(HttpStatus.CONFLICT,
                        "La cita solo se puede cancelar hasta las 23:59 del penúltimo día anterior.");
            }
            if (citas.cancelarCita(connection, citaId, usuarioId) != 1) {
                throw new CitasException(HttpStatus.CONFLICT, "La cita ya no se puede cancelar.");
            }
            return respuesta(new CitaFila(cita.id(), cita.inicio(), cita.fin(), "CANCELADA"), ahora);
        });
    }

    private List<LocalTime> huecosDisponibles(Connection connection, LocalDate fecha, LocalDateTime ahora) {
        Set<LocalDate> diasBloqueados = citas.buscarDiasBloqueados(connection, fecha, fecha);
        if (diasBloqueados.contains(fecha)) {
            return List.of();
        }
        if (esFinDeSemana(fecha) && !citas.existeArchivoBloqueo(connection, YearMonth.from(fecha))) {
            return List.of();
        }

        Map<LocalDate, List<BloqueoHorario>> bloqueosHorario =
                citas.buscarBloqueosHorario(connection, fecha, fecha);
        List<IntervaloCita> ocupadas = citas.buscarCitasConfirmadas(
                connection, fecha.atStartOfDay(), fecha.plusDays(1).atStartOfDay());
        return huecosDisponibles(fecha, ahora, ocupadas, bloqueosHorario.getOrDefault(fecha, List.of()));
    }

    private List<LocalTime> huecosDisponibles(LocalDate fecha,
                                             LocalDateTime ahora,
                                             List<IntervaloCita> ocupadas,
                                             List<BloqueoHorario> bloqueos) {
        return HorarioCitas.huecosDisponibles(fecha, ahora, ocupadas, bloqueos);
    }

    private boolean esFinDeSemana(LocalDate fecha) {
        return fecha.getDayOfWeek().getValue() >= 6;
    }

    private LocalDateTime ahora() {
        return LocalDateTime.now(clock);
    }

    private LocalDateTime limiteCancelacion(LocalDateTime inicio) {
        return inicio.toLocalDate().minusDays(2).atTime(23, 59, 59, 999_999_999);
    }

    private CitaResponse respuesta(CitaFila cita, LocalDateTime ahora) {
        LocalDateTime limite = limiteCancelacion(cita.inicio());
        boolean cancelable = cita.estado().equals("CONFIRMADA")
                && cita.inicio().isAfter(ahora)
                && !ahora.isAfter(limite);
        return new CitaResponse(
                cita.id(),
                cita.inicio().atZone(ZONA).toOffsetDateTime(),
                cita.fin().atZone(ZONA).toOffsetDateTime(),
                cita.estado(),
                cancelable,
                limite.atZone(ZONA).toOffsetDateTime());
    }

    private <T> T conConexion(Trabajo<T> trabajo) {
        Connection connection = DataSourceUtils.getConnection(dataSource);
        try {
            return trabajo.ejecutar(connection);
        } catch (SQLException e) {
            throw new RepositorioException("No se pudo completar la consulta de citas", e);
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    private <T> T enTransaccion(List<String> nombresBloqueo, Trabajo<T> trabajo) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalStateException("La operación de citas requiere una transacción Spring activa");
        }

        Connection connection = DataSourceUtils.getConnection(dataSource);
        List<String> bloqueosAdquiridos = new ArrayList<>();
        try {
            if (!nombresBloqueo.isEmpty()) {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        liberarBloqueos(connection, bloqueosAdquiridos);
                    }

                    @Override
                    public void afterCompletion(int status) {
                        if (status != STATUS_COMMITTED) {
                            liberarBloqueos(connection, bloqueosAdquiridos);
                        }
                    }
                });
            }

            for (String nombre : nombresBloqueo.stream().sorted().toList()) {
                if (!citas.adquirirBloqueoReserva(connection, nombre)) {
                    throw new CitasException(HttpStatus.CONFLICT,
                            "Hay otra operación de reserva en curso. Inténtalo de nuevo.");
                }
                bloqueosAdquiridos.add(nombre);
            }
            return trabajo.ejecutar(connection);
        } catch (SQLException e) {
            throw new RepositorioException("No se pudo completar la operación de citas", e);
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    private void liberarBloqueos(Connection connection, List<String> bloqueos) {
        for (int i = bloqueos.size() - 1; i >= 0; i--) {
            String nombre = bloqueos.get(i);
            try {
                citas.liberarBloqueoReserva(connection, nombre);
            } catch (RepositorioException e) {
                log.error("No se pudo liberar el bloqueo asesorado {}", nombre, e);
                try {
                    connection.abort(Runnable::run);
                } catch (SQLException abortError) {
                    e.addSuppressed(abortError);
                    log.error("No se pudo abortar la conexión con un bloqueo asesorado activo", abortError);
                }
                try {
                    dataSource.evictConnection(connection);
                } catch (RuntimeException evictionError) {
                    e.addSuppressed(evictionError);
                    log.error("No se pudo expulsar del pool la conexión con un bloqueo asesorado activo",
                            evictionError);
                }
                throw e;
            }
        }
    }

    @FunctionalInterface
    private interface Trabajo<T> {
        T ejecutar(Connection connection) throws SQLException;
    }
}
