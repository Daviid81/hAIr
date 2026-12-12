package es.hair.backend.auth;

import es.hair.backend.auth.exception.ReservaCorreoExpiradaException;
import es.hair.backend.auth.security.UsuarioAutenticado;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.sql.Connection;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Optional;
import javax.sql.DataSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.mock;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    private static final long RESERVATION_ID = 91L;
    private static final LocalDateTime NOW =
            LocalDateTime.of(2026, 12, 11, 12, 0);
    private static final Clock CLOCK =
            Clock.fixed(Instant.parse("2026-12-11T11:00:00Z"), ZoneId.of("Europe/Madrid"));
    private static final LocalDateTime EXPIRY = NOW.plusDays(7);

    @Mock
    private UsuarioDao usuarios;

    @Mock
    private ReservaCorreoDao reservasCorreo;

    private AuthService authService;

    @BeforeEach
    void setUp() {
        authService = servicio("");
    }

    @Test
    void creaUsuarioConNombrePredeterminadoCuandoFirebaseNoLoProporciona() {
        sincronizarNuevoUsuario(new FirebaseIdentity("uid-1", "persona@example.com", null, true),
                "Usuario", "Sin especificar");
    }

    @Test
    void completaApellidosCuandoFirebaseSoloProporcionaUnNombre() {
        sincronizarNuevoUsuario(new FirebaseIdentity("uid-2", "persona@example.com", "Madonna", true),
                "Madonna", "Sin especificar");
    }

    @Test
    void usuarioNoVerificadoQuedaPendienteYNoSeActiva() {
        FirebaseIdentity identity = new FirebaseIdentity("uid-pending", "Persona@Example.com", "Persona", false);
        when(usuarios.buscarPorFirebaseUid(identity.uid())).thenReturn(Optional.empty());
        when(usuarios.buscarPorEmail(identity.email())).thenReturn(Optional.empty());
        when(usuarios.crearDesdeFirebase(
                identity.uid(), "Persona", "Sin especificar", identity.email(), EstadoUsuario.PENDIENTE))
                .thenReturn(new Usuario(2L, identity.uid(), "Persona", "Sin especificar", identity.email(),
                        null, Rol.CLIENTE, EstadoUsuario.PENDIENTE, null));
        when(reservasCorreo.buscarReservaActiva(2L, identity.email())).thenReturn(Optional.empty());
        configurarCreacionReserva(2L, identity);

        assertEquals(new UsuarioAutenticado(
                        2L, identity.email(), Rol.CLIENTE, EstadoUsuario.PENDIENTE),
                authService.autenticar(identity));

        verify(reservasCorreo, never()).liberar(RESERVATION_ID);
    }

    @Test
    void usuarioPendienteSeActivaCuandoFirebaseVerificaElCorreo() {
        FirebaseIdentity identity = new FirebaseIdentity("uid-pending", "persona@example.com", "Persona", true);
        Usuario pendiente = new Usuario(3L, identity.uid(), "Persona", "Sin especificar", identity.email(),
                null, Rol.CLIENTE, EstadoUsuario.PENDIENTE, null);
        Usuario activo = new Usuario(3L, identity.uid(), "Persona", "Sin especificar", identity.email(),
                null, Rol.CLIENTE, EstadoUsuario.ACTIVO, null);
        when(usuarios.buscarPorFirebaseUid(identity.uid())).thenReturn(Optional.of(pendiente));
        when(usuarios.actualizarEstado(identity.uid(), EstadoUsuario.ACTIVO)).thenReturn(activo);
        when(reservasCorreo.buscarReservaActiva(3L, identity.email()))
                .thenReturn(Optional.of(reserva(3L, identity, EstadoReservaCorreo.RESERVADO, EXPIRY)));

        assertEquals(new UsuarioAutenticado(3L, identity.email(), Rol.CLIENTE, EstadoUsuario.ACTIVO),
                authService.autenticar(identity));

        verify(reservasCorreo).liberar(RESERVATION_ID);
    }

    @Test
    void reservaErrorSeReintentaDentroDeLosSieteDias() {
        FirebaseIdentity identity = new FirebaseIdentity(
                "uid-pending", "persona@example.com", "Persona", false);
        Usuario pendiente = new Usuario(3L, identity.uid(), "Persona", "Sin especificar", identity.email(),
                null, Rol.CLIENTE, EstadoUsuario.PENDIENTE, null);
        when(usuarios.buscarPorFirebaseUid(identity.uid())).thenReturn(Optional.of(pendiente));
        when(reservasCorreo.buscarReservaActiva(3L, identity.email()))
                .thenReturn(Optional.of(reserva(3L, identity, EstadoReservaCorreo.ERROR, EXPIRY)));
        when(reservasCorreo.reintentar(RESERVATION_ID, NOW)).thenReturn(true);

        assertEquals(EstadoUsuario.PENDIENTE, authService.autenticar(identity).estado());

        verify(reservasCorreo).reintentar(RESERVATION_ID, NOW);
        verify(reservasCorreo, never()).liberar(RESERVATION_ID);
    }

    @Test
    void reservaErrorExpiradaRevierteLaTransaccionYConservaLaAsociacionActiva() throws Exception {
        FirebaseIdentity identity = new FirebaseIdentity(
                "uid-pending", "persona@example.com", "Persona", false);
        Usuario activo = new Usuario(3L, identity.uid(), "Persona", "Sin especificar", identity.email(),
                null, Rol.CLIENTE, EstadoUsuario.ACTIVO, null);
        Usuario pendiente = new Usuario(3L, identity.uid(), "Persona", "Sin especificar", identity.email(),
                null, Rol.CLIENTE, EstadoUsuario.PENDIENTE, null);
        LocalDateTime expired = NOW.minusSeconds(1);
        when(usuarios.buscarPorFirebaseUid(identity.uid())).thenReturn(Optional.of(activo));
        when(usuarios.actualizarEstado(identity.uid(), EstadoUsuario.PENDIENTE)).thenReturn(pendiente);
        when(reservasCorreo.buscarReservaActiva(3L, identity.email()))
                .thenReturn(Optional.of(reserva(3L, identity, EstadoReservaCorreo.ERROR, expired)));
        when(reservasCorreo.reintentar(RESERVATION_ID, NOW)).thenReturn(false);

        DataSource dataSource = mock(DataSource.class);
        Connection transactionConnection = mock(Connection.class);
        when(dataSource.getConnection()).thenReturn(transactionConnection);
        when(transactionConnection.getAutoCommit()).thenReturn(true);
        AuthService transactionalService = servicioTransaccional(dataSource);

        assertThrows(ReservaCorreoExpiradaException.class,
                () -> transactionalService.autenticar(identity));

        verify(transactionConnection).rollback();
        verify(transactionConnection, never()).commit();
        verify(usuarios).actualizarEstado(identity.uid(), EstadoUsuario.PENDIENTE);
        verify(reservasCorreo).reintentar(RESERVATION_ID, NOW);
        verify(reservasCorreo, never()).liberar(RESERVATION_ID);
    }

    @Test
    void cambioDeCorreoMueveLaReservaEnElMismoOrdenDeOperacion() {
        FirebaseIdentity identity = new FirebaseIdentity(
                "uid-change", "nuevo@example.com", "Persona", true);
        Usuario anterior = new Usuario(8L, identity.uid(), "Persona", "Sin especificar",
                "anterior@example.com", null, Rol.CLIENTE, EstadoUsuario.ACTIVO, null);
        Usuario actualizado = new Usuario(8L, identity.uid(), "Persona", "Sin especificar",
                identity.email(), null, Rol.CLIENTE, EstadoUsuario.ACTIVO, null);
        when(usuarios.buscarPorFirebaseUid(identity.uid())).thenReturn(Optional.of(anterior));
        when(usuarios.buscarPorEmail(identity.email())).thenReturn(Optional.empty());
        when(usuarios.actualizarIdentidad(identity.uid(), identity.email(), EstadoUsuario.ACTIVO))
                .thenReturn(actualizado);
        when(reservasCorreo.buscarReservaActiva(8L, anterior.email()))
                .thenReturn(Optional.of(reserva(8L, identity, EstadoReservaCorreo.ERROR, EXPIRY)));
        when(reservasCorreo.buscarReservaActiva(8L, identity.email())).thenReturn(Optional.empty());
        configurarCreacionReserva(8L, identity);

        assertEquals(EstadoUsuario.ACTIVO, authService.autenticar(identity).estado());

        var order = inOrder(reservasCorreo, usuarios);
        order.verify(reservasCorreo).liberar(RESERVATION_ID);
        order.verify(usuarios).actualizarIdentidad(
                identity.uid(), identity.email(), EstadoUsuario.ACTIVO);
        order.verify(reservasCorreo).reservar(
                eq(identity.email()), eq(identity.uid()), eq(8L), anyString(), eq(EXPIRY));
        order.verify(reservasCorreo).liberar(RESERVATION_ID);
    }

    @Test
    void conflictoAlReservarNoSeConvierteEnAltaExitosa() {
        FirebaseIdentity identity = new FirebaseIdentity(
                "uid-conflict", "ocupado@example.com", "Persona", false);
        when(usuarios.buscarPorFirebaseUid(identity.uid())).thenReturn(Optional.empty());
        when(usuarios.buscarPorEmail(identity.email())).thenReturn(Optional.empty());
        when(usuarios.crearDesdeFirebase(
                identity.uid(), "Persona", "Sin especificar", identity.email(), EstadoUsuario.PENDIENTE))
                .thenReturn(new Usuario(9L, identity.uid(), "Persona", "Sin especificar",
                        identity.email(), null, Rol.CLIENTE, EstadoUsuario.PENDIENTE, null));
        when(reservasCorreo.buscarReservaActiva(9L, identity.email())).thenReturn(Optional.empty());
        when(reservasCorreo.reservar(eq(identity.email()), eq(identity.uid()), eq(9L),
                anyString(), eq(EXPIRY)))
                .thenThrow(new ReservaCorreoDao.ConflictoReservaCorreoException("correo ocupado"));

        assertThrows(ReservaCorreoDao.ConflictoReservaCorreoException.class,
                () -> authService.autenticar(identity));
    }

    @Test
    void soloElUidConfiguradoRecibeElRolAdministrador() {
        FirebaseIdentity identity = new FirebaseIdentity(
                "uid-barbero", "barbero@example.com", "Barbero", true);
        Usuario usuario = new Usuario(4L, identity.uid(), "Barbero", "Sin especificar",
                identity.email(), null, Rol.CLIENTE, EstadoUsuario.ACTIVO, null);
        AuthService servicioConUidAutorizado = servicio("uid-barbero");
        when(usuarios.buscarPorFirebaseUid(identity.uid())).thenReturn(Optional.of(usuario));
        when(reservasCorreo.buscarReservaActiva(4L, identity.email())).thenReturn(Optional.empty());

        assertEquals(new UsuarioAutenticado(
                4L, identity.email(), Rol.ADMIN, EstadoUsuario.ACTIVO),
                servicioConUidAutorizado.autenticar(identity));
    }

    @Test
    void rolAdminGuardadoEnMySqlNoAutorizaUnUidDistintoNiConConfiguracionVacia() {
        FirebaseIdentity identity = new FirebaseIdentity(
                "uid-cliente", "cliente@example.com", "Cliente", true);
        Usuario usuarioAdminEnBase = new Usuario(5L, identity.uid(), "Cliente", "Sin especificar",
                identity.email(), null, Rol.ADMIN, EstadoUsuario.ACTIVO, null);
        when(usuarios.buscarPorFirebaseUid(identity.uid())).thenReturn(Optional.of(usuarioAdminEnBase));
        when(reservasCorreo.buscarReservaActiva(5L, identity.email())).thenReturn(Optional.empty());

        assertEquals(Rol.CLIENTE, authService.autenticar(identity).rol());

        AuthService servicioConOtroUid = servicio("uid-barbero");
        assertEquals(Rol.CLIENTE, servicioConOtroUid.autenticar(identity).rol());
    }

    @Test
    void usuarioActualDevuelveElRolEfectivoDelUidAutenticado() {
        Usuario usuario = new Usuario(6L, "uid-barbero", "Barbero", "Apellido",
                "barbero@example.com", null, Rol.CLIENTE, EstadoUsuario.ACTIVO, null);
        when(usuarios.buscarPorId(6L)).thenReturn(Optional.of(usuario));

        var dto = authService.usuarioActual(
                new UsuarioAutenticado(6L, usuario.email(), Rol.ADMIN, EstadoUsuario.ACTIVO));

        assertEquals(Rol.ADMIN, dto.rol());
    }

    private void sincronizarNuevoUsuario(FirebaseIdentity identity, String expectedName, String expectedSurname) {
        when(usuarios.buscarPorFirebaseUid(identity.uid())).thenReturn(Optional.empty());
        when(usuarios.buscarPorEmail(identity.email())).thenReturn(Optional.empty());
        when(usuarios.crearDesdeFirebase(
                identity.uid(), expectedName, expectedSurname, identity.email(), EstadoUsuario.ACTIVO))
                .thenReturn(new Usuario(1L, identity.uid(), expectedName, expectedSurname, identity.email(),
                        null, Rol.CLIENTE, EstadoUsuario.ACTIVO, null));
        when(reservasCorreo.buscarReservaActiva(1L, identity.email())).thenReturn(Optional.empty());
        configurarCreacionReserva(1L, identity);

        assertEquals(new UsuarioAutenticado(1L, identity.email(), Rol.CLIENTE, EstadoUsuario.ACTIVO),
                authService.autenticar(identity));
        verify(usuarios).crearDesdeFirebase(
                identity.uid(), expectedName, expectedSurname, identity.email(), EstadoUsuario.ACTIVO);
        verify(reservasCorreo).liberar(RESERVATION_ID);
    }

    private void configurarCreacionReserva(long usuarioId, FirebaseIdentity identity) {
        when(reservasCorreo.reservar(eq(identity.email()), eq(identity.uid()), eq(usuarioId),
                anyString(), eq(EXPIRY))).thenReturn(RESERVATION_ID);
        when(reservasCorreo.buscarPorUsuarioYClave(eq(usuarioId), anyString()))
                .thenAnswer(invocation -> Optional.of(new ReservaCorreoDao.ReservaCorreo(
                        RESERVATION_ID, identity.email(), identity.uid(), usuarioId,
                        invocation.getArgument(1), EstadoReservaCorreo.RESERVADO, EXPIRY)));
    }

    private ReservaCorreoDao.ReservaCorreo reserva(
            long usuarioId, FirebaseIdentity identity, EstadoReservaCorreo estado, LocalDateTime expiraEn) {
        return new ReservaCorreoDao.ReservaCorreo(
                RESERVATION_ID, identity.email(), identity.uid(), usuarioId,
                "reserva-test", estado, expiraEn);
    }

    private AuthService servicio(String adminUid) {
        return new AuthService(usuarios, reservasCorreo, adminUid, CLOCK);
    }

    private AuthService servicioTransaccional(DataSource dataSource) {
        ProxyFactory proxyFactory = new ProxyFactory(servicio(""));
        proxyFactory.setProxyTargetClass(true);
        proxyFactory.addAdvice(new TransactionInterceptor(
                new DataSourceTransactionManager(dataSource),
                new AnnotationTransactionAttributeSource()));
        return (AuthService) proxyFactory.getProxy();
    }
}
