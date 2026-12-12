package es.hair.backend.citas;

import com.zaxxer.hikari.HikariDataSource;
import es.hair.backend.auth.exception.RepositorioException;
import es.hair.backend.citas.CitasDao.CitaFila;
import es.hair.backend.citas.CitasDtos.CitaResponse;
import es.hair.backend.citas.CitasDtos.ReservaRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CitasServiceTest {

    private static final ZoneId ZONA = ZoneId.of("Europe/Madrid");
    private static final LocalDate LUNES = LocalDate.of(2030, 6, 10);
    private static final LocalDate DOMINGO = LocalDate.of(2030, 6, 9);

    @Mock
    private HikariDataSource dataSource;
    @Mock
    private CitasDao citasDao;
    @Mock
    private Connection connection;

    private CitasService service;
    private TransactionTemplate transactionTemplate;

    @BeforeEach
    void setUp() {
        transactionTemplate = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        service = new CitasService(
                dataSource,
                citasDao,
                Clock.fixed(Instant.parse("2026-12-05T11:00:00Z"), ZONA));
    }

    @Test
    void finDeSemanaSinPlantillaMensualSeMantieneCerrado() {
        prepararConexion();
        when(citasDao.buscarDiasBloqueados(connection, DOMINGO, DOMINGO)).thenReturn(Set.of());
        when(citasDao.existeArchivoBloqueo(connection, YearMonth.from(DOMINGO))).thenReturn(false);

        assertEquals(List.of(), service.huecosDisponibles(DOMINGO));
        verify(citasDao, never()).buscarCitasConfirmadas(
                eq(connection), eq(DOMINGO.atStartOfDay()), eq(DOMINGO.plusDays(1).atStartOfDay()));
    }

    @Test
    void diaBloqueadoSeCierraAntesDeComprobarLaPlantilla() {
        prepararConexion();
        when(citasDao.buscarDiasBloqueados(connection, DOMINGO, DOMINGO)).thenReturn(Set.of(DOMINGO));

        assertEquals(List.of(), service.huecosDisponibles(DOMINGO));
        verify(citasDao, never()).existeArchivoBloqueo(connection, YearMonth.from(DOMINGO));
    }

    @Test
    void finDeSemanaConPlantillaSeAbreSiHayHuecos() {
        prepararConexion();
        when(citasDao.buscarDiasBloqueados(connection, DOMINGO, DOMINGO)).thenReturn(Set.of());
        when(citasDao.existeArchivoBloqueo(connection, YearMonth.from(DOMINGO))).thenReturn(true);
        when(citasDao.buscarBloqueosHorario(connection, DOMINGO, DOMINGO)).thenReturn(Map.of());
        when(citasDao.buscarCitasConfirmadas(
                connection, DOMINGO.atStartOfDay(), DOMINGO.plusDays(1).atStartOfDay())).thenReturn(List.of());

        assertEquals(11, service.huecosDisponibles(DOMINGO).size());
    }

    @Test
    void reservaRevalidaDisponibilidadYGuardaUnaCitaConfirmada() throws Exception {
        prepararTransaccion();
        when(citasDao.adquirirBloqueoReserva(eq(connection), anyString())).thenReturn(true);
        when(citasDao.existeCitaFuturaConfirmada(eq(connection), eq(7L), org.mockito.ArgumentMatchers.any()))
                .thenReturn(false);
        when(citasDao.buscarDiasBloqueados(connection, LUNES, LUNES)).thenReturn(Set.of());
        when(citasDao.buscarBloqueosHorario(connection, LUNES, LUNES)).thenReturn(Map.of());
        when(citasDao.buscarCitasConfirmadas(
                connection, LUNES.atStartOfDay(), LUNES.plusDays(1).atStartOfDay())).thenReturn(List.of());
        when(citasDao.insertarCita(connection, 7L, LUNES.atTime(10, 0), LUNES.atTime(10, 40)))
                .thenReturn(41L);

        CitaResponse result = enTransaccion(
                () -> service.reservar(7L, new ReservaRequest(LUNES, LocalTime.of(10, 0))));

        assertEquals(41L, result.id());
        assertEquals("CONFIRMADA", result.estado());
        verify(connection).commit();
        verify(citasDao, times(2)).liberarBloqueoReserva(eq(connection), anyString());
        InOrder orden = inOrder(connection, citasDao);
        orden.verify(connection).commit();
        orden.verify(citasDao, times(2)).liberarBloqueoReserva(eq(connection), anyString());
    }

    @Test
    void impideSegundaCitaFuturaDelMismoCliente() throws Exception {
        prepararTransaccion();
        when(citasDao.adquirirBloqueoReserva(eq(connection), anyString())).thenReturn(true);
        when(citasDao.existeCitaFuturaConfirmada(eq(connection), eq(7L), org.mockito.ArgumentMatchers.any()))
                .thenReturn(true);

        CitasException exception = assertThrows(CitasException.class,
                () -> enTransaccion(
                        () -> service.reservar(7L, new ReservaRequest(LUNES, LocalTime.of(10, 0)))));

        assertEquals(HttpStatus.CONFLICT, exception.status());
        verify(citasDao, never()).insertarCita(
                eq(connection), eq(7L), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
        verify(connection).rollback();
        verify(citasDao, times(2)).liberarBloqueoReserva(eq(connection), anyString());
        InOrder orden = inOrder(connection, citasDao);
        orden.verify(connection).rollback();
        orden.verify(citasDao, times(2)).liberarBloqueoReserva(eq(connection), anyString());
    }

    @Test
    void fallaAlLiberarTrasCommitYExpulsaLaConexionAunqueFalleAbort() throws Exception {
        prepararTransaccion();
        prepararReservaValida();
        doThrow(new RepositorioException("No se pudo liberar el bloqueo"))
                .when(citasDao).liberarBloqueoReserva(eq(connection), anyString());
        doThrow(new SQLException("Abort rechazado"))
                .when(connection).abort(org.mockito.ArgumentMatchers.any(Executor.class));

        assertThrows(RepositorioException.class,
                () -> enTransaccion(() -> service.reservar(
                        7L, new ReservaRequest(LUNES, LocalTime.of(10, 0)))));

        verify(connection).commit();
        verify(connection, never()).rollback();
        verify(connection).abort(org.mockito.ArgumentMatchers.any(Executor.class));
        verify(dataSource).evictConnection(connection);
        verify(citasDao).liberarBloqueoReserva(eq(connection), anyString());
    }

    @Test
    void cancelacionMarcaLaCitaComoCanceladaSinBorrarla() throws Exception {
        prepararTransaccion();
        LocalDate fecha = LocalDate.of(2026, 12, 10);
        CitaFila fila = new CitaFila(31L, fecha.atTime(10, 0), fecha.atTime(10, 40), "CONFIRMADA");
        when(citasDao.buscarCitaDeUsuario(connection, 31, 7)).thenReturn(Optional.of(fila));
        when(citasDao.cancelarCita(connection, 31, 7)).thenReturn(1);

        CitaResponse result = enTransaccion(() -> service.cancelar(7, 31));

        assertEquals("CANCELADA", result.estado());
        verify(citasDao).cancelarCita(connection, 31, 7);
        verify(connection).commit();
    }

    @Test
    void rechazaLaCancelacionDespuesDelLimiteDeLas2359DelPenultimoDia() throws Exception {
        prepararTransaccion();
        LocalDate fecha = LocalDate.of(2026, 12, 7);
        CitaFila fila = new CitaFila(31L, fecha.atTime(10, 0), fecha.atTime(10, 40), "CONFIRMADA");
        when(citasDao.buscarCitaDeUsuario(connection, 31, 7)).thenReturn(Optional.of(fila));
        CitasService servicioTarde = new CitasService(
                dataSource,
                citasDao,
                Clock.fixed(Instant.parse("2026-12-06T12:00:00Z"), ZONA));

        CitasException exception = assertThrows(CitasException.class,
                () -> enTransaccion(() -> servicioTarde.cancelar(7, 31)));

        assertEquals(HttpStatus.CONFLICT, exception.status());
        verify(citasDao, never()).cancelarCita(connection, 31, 7);
        verify(connection).rollback();
    }

    private <T> T enTransaccion(Supplier<T> operacion) {
        return transactionTemplate.execute(status -> operacion.get());
    }

    private void prepararConexion() {
        try {
            when(dataSource.getConnection()).thenReturn(connection);
        } catch (SQLException e) {
            throw new AssertionError("No se pudo configurar la conexión de prueba", e);
        }
    }

    private void prepararTransaccion() {
        prepararConexion();
        try {
            when(connection.getAutoCommit()).thenReturn(true);
        } catch (SQLException e) {
            throw new AssertionError("No se pudo configurar la transacción de prueba", e);
        }
    }

    private void prepararReservaValida() throws Exception {
        when(citasDao.adquirirBloqueoReserva(eq(connection), anyString())).thenReturn(true);
        when(citasDao.existeCitaFuturaConfirmada(eq(connection), eq(7L), org.mockito.ArgumentMatchers.any()))
                .thenReturn(false);
        when(citasDao.buscarDiasBloqueados(connection, LUNES, LUNES)).thenReturn(Set.of());
        when(citasDao.buscarBloqueosHorario(connection, LUNES, LUNES)).thenReturn(Map.of());
        when(citasDao.buscarCitasConfirmadas(
                connection, LUNES.atStartOfDay(), LUNES.plusDays(1).atStartOfDay())).thenReturn(List.of());
        when(citasDao.insertarCita(connection, 7L, LUNES.atTime(10, 0), LUNES.atTime(10, 40)))
                .thenReturn(41L);
    }
}
