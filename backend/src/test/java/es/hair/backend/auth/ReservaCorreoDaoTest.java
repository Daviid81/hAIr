package es.hair.backend.auth;

import es.hair.backend.auth.exception.RepositorioException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementCreator;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.aop.framework.ProxyFactory;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.invocation.InvocationOnMock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReservaCorreoDaoTest {

    private static final String EMAIL = "Usuario+Hair@Example.com";
    private static final String UID = "firebase-uid";
    private static final long USER_ID = 7L;
    private static final long RESERVATION_ID = 41L;
    private static final String IDEMPOTENCY_KEY = "request-1";
    private static final LocalDateTime EXPIRY = LocalDateTime.of(2026, 12, 31, 23, 59);

    @Mock
    private JdbcTemplate jdbcTemplate;

    private ReservaCorreoDao dao;

    @BeforeEach
    void setUp() {
        dao = new ReservaCorreoDao(jdbcTemplate);
    }

    @Test
    void exigeUsuarioLocalYClaveIdempotenciaAntesDeAccederALaBase() {
        assertThrows(NullPointerException.class, () -> dao.reservar(
                "usuario@example.com", UID, null, IDEMPOTENCY_KEY, EXPIRY));
        assertThrows(NullPointerException.class, () -> dao.reservar(
                "usuario@example.com", UID, USER_ID, null, EXPIRY));

        verifyNoInteractions(jdbcTemplate);
    }

    @Test
    void creaReservaYAsociacionConservandoExactamenteElCorreo() throws Exception {
        configurarInsercionDeReserva(RESERVATION_ID);
        when(jdbcTemplate.update(
                contains("INSERT INTO correo_reserva_activa"), any(Object[].class)))
                .thenReturn(1);

        assertEquals(RESERVATION_ID, dao.reservar(
                EMAIL, UID, USER_ID, IDEMPOTENCY_KEY, EXPIRY));

        ArgumentCaptor<PreparedStatementCreator> creatorCaptor =
                ArgumentCaptor.forClass(PreparedStatementCreator.class);
        ArgumentCaptor<KeyHolder> keyHolderCaptor = ArgumentCaptor.forClass(KeyHolder.class);
        verify(jdbcTemplate).update(creatorCaptor.capture(), keyHolderCaptor.capture());
        Connection connection = org.mockito.Mockito.mock(Connection.class);
        PreparedStatement statement = org.mockito.Mockito.mock(PreparedStatement.class);
        when(connection.prepareStatement(anyString(), eq(java.sql.Statement.RETURN_GENERATED_KEYS)))
                .thenReturn(statement);
        creatorCaptor.getValue().createPreparedStatement(connection);
        verify(statement).setString(1, EMAIL);
        verify(statement).setString(2, UID);
        verify(statement).setLong(3, USER_ID);
        verify(statement).setString(4, IDEMPOTENCY_KEY);
        verify(statement).setTimestamp(5, Timestamp.valueOf(EXPIRY));
    }

    @Test
    void reintentoIdempotenteDevuelveLaReservaExistenteSinCrearOtraAsociacion() throws Exception {
        when(jdbcTemplate.update(any(PreparedStatementCreator.class), any(KeyHolder.class)))
                .thenThrow(new DuplicateKeyException("duplicate idempotency key"));
        stubExistingReservation(EMAIL, UID, USER_ID, EstadoReservaCorreo.RESERVADO, EXPIRY);
        stubActiveAssociation(true);

        assertEquals(RESERVATION_ID, dao.reservar(
                EMAIL, UID, USER_ID, IDEMPOTENCY_KEY, EXPIRY));

        verify(jdbcTemplate, never()).update(
                contains("INSERT INTO correo_reserva_activa"), any(Object[].class));
    }

    @Test
    void mismaClaveConDatosDiferentesProduceConflictoDeNegocio() throws Exception {
        when(jdbcTemplate.update(any(PreparedStatementCreator.class), any(KeyHolder.class)))
                .thenThrow(new DuplicateKeyException("duplicate idempotency key"));
        stubExistingReservation("otro@example.com", UID, USER_ID,
                EstadoReservaCorreo.RESERVADO, EXPIRY);

        assertThrows(ReservaCorreoDao.ConflictoReservaCorreoException.class,
                () -> dao.reservar(EMAIL, UID, USER_ID, IDEMPOTENCY_KEY, EXPIRY));

        verify(jdbcTemplate, never()).update(
                contains("INSERT INTO correo_reserva_activa"), any(Object[].class));
        verify(jdbcTemplate, never()).query(
                contains("FROM correo_reserva_activa"), any(RowMapper.class), any(Object[].class));
    }

    @Test
    void mismaClaveConOtroUidProduceConflictoDeNegocio() throws Exception {
        when(jdbcTemplate.update(any(PreparedStatementCreator.class), any(KeyHolder.class)))
                .thenThrow(new DuplicateKeyException("duplicate idempotency key"));
        stubExistingReservation(EMAIL, "different-firebase-uid", USER_ID,
                EstadoReservaCorreo.RESERVADO, EXPIRY);

        assertThrows(ReservaCorreoDao.ConflictoReservaCorreoException.class,
                () -> dao.reservar(EMAIL, UID, USER_ID, IDEMPOTENCY_KEY, EXPIRY));
    }

    @Test
    void mismaClaveConOtraExpiracionProduceConflictoDeNegocio() throws Exception {
        when(jdbcTemplate.update(any(PreparedStatementCreator.class), any(KeyHolder.class)))
                .thenThrow(new DuplicateKeyException("duplicate idempotency key"));
        stubExistingReservation(EMAIL, UID, USER_ID, EstadoReservaCorreo.RESERVADO,
                EXPIRY.plusMinutes(1));

        assertThrows(ReservaCorreoDao.ConflictoReservaCorreoException.class,
                () -> dao.reservar(EMAIL, UID, USER_ID, IDEMPOTENCY_KEY, EXPIRY));
    }

    @Test
    void reintentoDeReservaLiberadaDevuelveElRegistroSinReactivarElCorreo() throws Exception {
        when(jdbcTemplate.update(any(PreparedStatementCreator.class), any(KeyHolder.class)))
                .thenThrow(new DuplicateKeyException("duplicate idempotency key"));
        stubExistingReservation(EMAIL, UID, USER_ID, EstadoReservaCorreo.LIBERADO, EXPIRY);
        stubActiveAssociation(false);

        assertEquals(RESERVATION_ID, dao.reservar(
                EMAIL, UID, USER_ID, IDEMPOTENCY_KEY, EXPIRY));

        verify(jdbcTemplate, never()).update(
                contains("INSERT INTO correo_reserva_activa"), any(Object[].class));
    }

    @Test
    void colisionDelCorreoProvocaRollbackSpringDeLaReservaInsertada() throws Exception {
        configurarInsercionDeReserva(RESERVATION_ID);
        when(jdbcTemplate.update(
                contains("INSERT INTO correo_reserva_activa"), any(Object[].class)))
                .thenThrow(new DuplicateKeyException("email already active"));

        DataSource dataSource = org.mockito.Mockito.mock(DataSource.class);
        Connection transactionConnection = org.mockito.Mockito.mock(Connection.class);
        when(dataSource.getConnection()).thenReturn(transactionConnection);
        when(transactionConnection.getAutoCommit()).thenReturn(true);
        DataSourceTransactionManager transactionManager =
                new DataSourceTransactionManager(dataSource);
        ProxyFactory proxyFactory = new ProxyFactory(dao);
        proxyFactory.setProxyTargetClass(true);
        proxyFactory.addAdvice(new TransactionInterceptor(
                transactionManager, new AnnotationTransactionAttributeSource()));
        ReservaCorreoDao transactionalDao = (ReservaCorreoDao) proxyFactory.getProxy();

        assertThrows(
                ReservaCorreoDao.ConflictoReservaCorreoException.class,
                () -> transactionalDao.reservar(EMAIL, UID, USER_ID, IDEMPOTENCY_KEY, EXPIRY));

        verify(transactionConnection).rollback();
        verify(transactionConnection, never()).commit();
    }

    @Test
    void errorDeClaveForaneaSeTraduceAExcepcionDeRepositorio() {
        when(jdbcTemplate.update(any(PreparedStatementCreator.class), any(KeyHolder.class)))
                .thenThrow(new DataIntegrityViolationException("foreign key"));

        assertThrows(RepositorioException.class, () -> dao.reservar(
                EMAIL, UID, USER_ID, IDEMPOTENCY_KEY, EXPIRY));
    }

    @Test
    void marcarErrorEsIdempotenteYConservaLaRetencion() throws Exception {
        stubLockedState(EstadoReservaCorreo.RESERVADO, EXPIRY);
        stubActiveAssociation(true);
        when(jdbcTemplate.update(startsWith("UPDATE reserva_correo SET estado = 'ERROR'"),
                any(Object[].class))).thenReturn(1);

        dao.marcarError(RESERVATION_ID);
        verify(jdbcTemplate).update(startsWith("UPDATE reserva_correo SET estado = 'ERROR'"),
                any(Object[].class));

        when(jdbcTemplate.query(contains("FROM reserva_correo WHERE id = ? FOR UPDATE"),
                any(ResultSetExtractor.class), any(Object[].class)))
                .thenAnswer(invocation -> reservaBloqueada(
                        invocation, EstadoReservaCorreo.ERROR, EXPIRY));
        dao.marcarError(RESERVATION_ID);

        verify(jdbcTemplate, times(2)).query(contains("FROM correo_reserva_activa"),
                any(RowMapper.class), any(Object[].class));
    }

    @Test
    void liberaUnaReservaEnErrorYEliminaSuAsociacionActiva() throws Exception {
        stubLockedState(EstadoReservaCorreo.ERROR, EXPIRY);
        when(jdbcTemplate.update(startsWith("DELETE FROM correo_reserva_activa"),
                any(Object[].class))).thenReturn(1);
        when(jdbcTemplate.update(startsWith("UPDATE reserva_correo SET estado = 'LIBERADO'"),
                any(Object[].class))).thenReturn(1);

        dao.liberar(RESERVATION_ID);

        var order = inOrder(jdbcTemplate);
        order.verify(jdbcTemplate).update(startsWith("DELETE FROM correo_reserva_activa"),
                any(Object[].class));
        order.verify(jdbcTemplate).update(startsWith("UPDATE reserva_correo SET estado = 'LIBERADO'"),
                any(Object[].class));
    }

    @Test
    void liberarRegistroYaLiberadoEsNoOpSoloSiNoQuedaAsociacionActiva() throws Exception {
        stubLockedState(EstadoReservaCorreo.LIBERADO, EXPIRY);
        stubActiveAssociation(false);

        dao.liberar(RESERVATION_ID);

        verify(jdbcTemplate, never()).update(anyString(), any(Object[].class));
    }

    @Test
    void registroLiberadoConAsociacionResidualEsInconsistencia() throws Exception {
        stubLockedState(EstadoReservaCorreo.LIBERADO, EXPIRY);
        stubActiveAssociation(true);

        assertThrows(RepositorioException.class, () -> dao.liberar(RESERVATION_ID));

        verify(jdbcTemplate, never()).update(anyString(), any(Object[].class));
    }

    @Test
    void reintentaUnaReservaEnErrorSoloAntesDeLaExpiracion() throws Exception {
        stubLockedState(EstadoReservaCorreo.ERROR, EXPIRY);
        stubActiveAssociation(true);
        when(jdbcTemplate.update(startsWith("UPDATE reserva_correo SET estado = 'RESERVADO'"),
                any(Object[].class))).thenReturn(1);

        assertTrue(dao.reintentar(RESERVATION_ID, EXPIRY.minusSeconds(1)));

        verify(jdbcTemplate).update(startsWith("UPDATE reserva_correo SET estado = 'RESERVADO'"),
                any(Object[].class));
    }

    @Test
    void reservaErrorExpiradaNoSeReintentaNiSeLiberaYConservaLaAsociacionActiva() throws Exception {
        stubLockedState(EstadoReservaCorreo.ERROR, EXPIRY);
        stubActiveAssociation(true);

        assertFalse(dao.reintentar(RESERVATION_ID, EXPIRY));

        verify(jdbcTemplate).query(contains("FROM correo_reserva_activa"),
                any(RowMapper.class), any(Object[].class));
        verify(jdbcTemplate, never()).update(anyString(), any(Object[].class));
    }

    @Test
    void buscarReservaActivaDevuelveSuEstadoYFechaDeExpiracion() throws Exception {
        when(jdbcTemplate.query(contains("JOIN reserva_correo r"),
                any(RowMapper.class), any(Object[].class))).thenAnswer(invocation -> {
            @SuppressWarnings("unchecked")
            RowMapper<ReservaCorreoDao.ReservaCorreo> mapper =
                    (RowMapper<ReservaCorreoDao.ReservaCorreo>) invocation.getArgument(1);
            ResultSet resultSet = org.mockito.Mockito.mock(ResultSet.class);
            when(resultSet.getLong("id")).thenReturn(RESERVATION_ID);
            when(resultSet.getString("email_original")).thenReturn(EMAIL);
            when(resultSet.getString("firebase_uid")).thenReturn(UID);
            when(resultSet.getLong("usuario_id")).thenReturn(USER_ID);
            when(resultSet.getString("clave_idempotencia")).thenReturn(IDEMPOTENCY_KEY);
            when(resultSet.getString("estado")).thenReturn(EstadoReservaCorreo.ERROR.name());
            when(resultSet.getTimestamp("expira_en")).thenReturn(Timestamp.valueOf(EXPIRY));
            return List.of(mapper.mapRow(resultSet, 0));
        });

        var reservation = dao.buscarReservaActiva(USER_ID, EMAIL).orElseThrow();

        assertEquals(EstadoReservaCorreo.ERROR, reservation.estado());
        assertEquals(EXPIRY, reservation.expiraEn());
        assertEquals(IDEMPOTENCY_KEY, reservation.claveIdempotencia());
    }

    @Test
    void consultaErroresPendientesNoLiberaReservasPorExpiracion() throws Exception {
        when(jdbcTemplate.query(contains("FROM reserva_correo r"), any(RowMapper.class),
                any(Object[].class))).thenAnswer(invocation -> {
            @SuppressWarnings("unchecked")
            RowMapper<ReservaCorreoDao.ReservaCorreoPendiente> mapper =
                    (RowMapper<ReservaCorreoDao.ReservaCorreoPendiente>) invocation.getArgument(1);
            ResultSet resultSet = org.mockito.Mockito.mock(ResultSet.class);
            when(resultSet.getBoolean("tiene_asociacion_activa")).thenReturn(true);
            when(resultSet.getLong("id")).thenReturn(RESERVATION_ID);
            when(resultSet.getString("email_original")).thenReturn(EMAIL);
            when(resultSet.getString("firebase_uid")).thenReturn(UID);
            when(resultSet.getLong("usuario_id")).thenReturn(USER_ID);
            when(resultSet.getString("clave_idempotencia")).thenReturn(IDEMPOTENCY_KEY);
            when(resultSet.getTimestamp("expira_en")).thenReturn(Timestamp.valueOf(EXPIRY));
            return List.of(mapper.mapRow(resultSet, 0));
        });

        List<ReservaCorreoDao.ReservaCorreoPendiente> pendientes =
                dao.buscarErroresPendientes(10);

        assertEquals(1, pendientes.size());
        assertEquals(RESERVATION_ID, pendientes.getFirst().id());
        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate).query(sqlCaptor.capture(), any(RowMapper.class), any(Object[].class));
        assertTrue(sqlCaptor.getValue().contains("WHERE r.estado = 'ERROR'"));
        assertFalse(sqlCaptor.getValue().contains("expira_en <"));
        verify(jdbcTemplate, never()).update(anyString(), any(Object[].class));
    }

    private void configurarInsercionDeReserva(long generatedId) throws Exception {
        doAnswer(invocation -> {
            KeyHolder keyHolder = invocation.getArgument(1);
            keyHolder.getKeyList().add(Map.of("GENERATED_KEY", generatedId));
            return 1;
        }).when(jdbcTemplate).update(any(PreparedStatementCreator.class), any(KeyHolder.class));
    }

    private void stubExistingReservation(String email, String uid, long userId,
                                         EstadoReservaCorreo state, LocalDateTime expiry)
            throws Exception {
        when(jdbcTemplate.query(contains("FROM reserva_correo"), any(RowMapper.class),
                any(Object[].class))).thenAnswer(invocation -> {
            @SuppressWarnings("unchecked")
            RowMapper<Object> mapper = (RowMapper<Object>) invocation.getArgument(1);
            ResultSet resultSet = org.mockito.Mockito.mock(ResultSet.class);
            when(resultSet.getLong("id")).thenReturn(RESERVATION_ID);
            when(resultSet.getString("email_original")).thenReturn(email);
            when(resultSet.getString("firebase_uid")).thenReturn(uid);
            when(resultSet.getLong("usuario_id")).thenReturn(userId);
            when(resultSet.getString("clave_idempotencia")).thenReturn(IDEMPOTENCY_KEY);
            when(resultSet.getString("estado")).thenReturn(state.name());
            when(resultSet.getTimestamp("expira_en")).thenReturn(Timestamp.valueOf(expiry));
            return List.of(mapper.mapRow(resultSet, 0));
        });
    }

    private void stubActiveAssociation(boolean exists) throws Exception {
        doAnswer(invocation -> exists ? List.of(1) : List.of())
                .when(jdbcTemplate).query(contains("FROM correo_reserva_activa"),
                        any(RowMapper.class), any(Object[].class));
    }

    private void stubLockedState(EstadoReservaCorreo state, LocalDateTime expiry) throws Exception {
        when(jdbcTemplate.query(contains("FROM reserva_correo WHERE id = ? FOR UPDATE"),
                any(ResultSetExtractor.class), any(Object[].class)))
                .thenAnswer(invocation -> reservaBloqueada(invocation, state, expiry));
    }

    private Object reservaBloqueada(InvocationOnMock invocation, EstadoReservaCorreo state,
                                    LocalDateTime expiry)
            throws Exception {
        ResultSet resultSet = org.mockito.Mockito.mock(ResultSet.class);
        when(resultSet.next()).thenReturn(true);
        when(resultSet.getLong("id")).thenReturn(RESERVATION_ID);
        when(resultSet.getString("email_original")).thenReturn(EMAIL);
        when(resultSet.getString("firebase_uid")).thenReturn(UID);
        when(resultSet.getLong("usuario_id")).thenReturn(USER_ID);
        when(resultSet.getString("clave_idempotencia")).thenReturn(IDEMPOTENCY_KEY);
        when(resultSet.getString("estado")).thenReturn(state.name());
        when(resultSet.getTimestamp("expira_en")).thenReturn(Timestamp.valueOf(expiry));
        @SuppressWarnings("unchecked")
        ResultSetExtractor<Object> extractor = (ResultSetExtractor<Object>) invocation.getArgument(1);
        return extractor.extractData(resultSet);
    }
}
