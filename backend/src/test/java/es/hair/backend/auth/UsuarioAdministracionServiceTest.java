package es.hair.backend.auth;

import es.hair.backend.citas.CitasException;
import es.hair.backend.auth.dto.PaginaUsuariosAdminResponse;
import es.hair.backend.auth.dto.UsuarioAdminResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class UsuarioAdministracionServiceTest {

    private static final Long USUARIO_ID = 8L;
    private static final Long ADMIN_ID = 2L;
    private static final String FIREBASE_UID = "firebase-uid";
    private static final String EMAIL = "cliente@example.invalid";

    private UsuarioDao usuarioDao;
    private ReservaCorreoDao reservaCorreoDao;
    private UsuarioEliminacionDao eliminacionDao;
    private UsuarioAdministracionService servicio;

    @BeforeEach
    void prepararServicio() {
        usuarioDao = mock(UsuarioDao.class);
        reservaCorreoDao = mock(ReservaCorreoDao.class);
        eliminacionDao = mock(UsuarioEliminacionDao.class);
        servicio = new UsuarioAdministracionService(usuarioDao, reservaCorreoDao, eliminacionDao);
    }

    @Test
    void listaSoloLaPaginaSolicitadaYDevuelveElTotal() {
        Usuario cliente = usuario(EstadoUsuario.ACTIVO);
        when(usuarioDao.contarClientesParaAdministracion("ana", EstadoUsuario.ACTIVO))
                .thenReturn(21L);
        when(usuarioDao.buscarClientesParaAdministracion("ana", EstadoUsuario.ACTIVO, 10, 10))
                .thenReturn(List.of(cliente));

        PaginaUsuariosAdminResponse resultado =
                servicio.listarClientes(1, 10, " Ana ", EstadoUsuario.ACTIVO);

        assertEquals(List.of(UsuarioAdminResponse.desde(cliente)), resultado.content());
        assertEquals(1, resultado.page());
        assertEquals(10, resultado.size());
        assertEquals(21, resultado.totalElements());
        assertEquals(3, resultado.totalPages());
        verify(usuarioDao).buscarClientesParaAdministracion("ana", EstadoUsuario.ACTIVO, 10, 10);
    }

    @Test
    void ajustaLaPaginaSolicitadaCuandoLosResultadosSeReducen() {
        when(usuarioDao.contarClientesParaAdministracion("", null)).thenReturn(12L);
        when(usuarioDao.buscarClientesParaAdministracion("", null, 10, 10))
                .thenReturn(List.of(usuario(EstadoUsuario.ACTIVO)));

        PaginaUsuariosAdminResponse resultado = servicio.listarClientes(4, 10, "", null);

        assertEquals(1, resultado.page());
        assertEquals(2, resultado.totalPages());
        verify(usuarioDao).buscarClientesParaAdministracion("", null, 10, 10);
    }

    @Test
    void rechazaPaginacionFueraDeRangoSinConsultarLaBase() {
        assertThrows(CitasException.class,
                () -> servicio.listarClientes(-1, 10, "", null));
        assertThrows(CitasException.class,
                () -> servicio.listarClientes(0, 101, "", null));
        assertThrows(CitasException.class,
                () -> servicio.listarClientes(Integer.MAX_VALUE, 100, "", null));
        assertThrows(CitasException.class,
                () -> servicio.listarClientes(0, 10, "x".repeat(101), null));

        verifyNoInteractions(usuarioDao);
    }

    @Test
    void desactivaLaCuentaLiberaLaReservaDeCorreoYConservaSuIdentidad() {
        Usuario activo = usuario(EstadoUsuario.ACTIVO);
        Usuario inactivo = usuario(EstadoUsuario.INACTIVO);
        when(usuarioDao.buscarPorId(USUARIO_ID)).thenReturn(Optional.of(activo));
        when(usuarioDao.buscarPorIdParaActualizar(USUARIO_ID)).thenReturn(Optional.of(activo));
        when(reservaCorreoDao.buscarReservaActiva(USUARIO_ID, EMAIL))
                .thenReturn(Optional.of(new ReservaCorreoDao.ReservaCorreo(
                        20L, EMAIL, FIREBASE_UID, USUARIO_ID, "key",
                        EstadoReservaCorreo.RESERVADO, LocalDateTime.now())));
        when(usuarioDao.actualizarEstadoPorId(USUARIO_ID, EstadoUsuario.INACTIVO))
                .thenReturn(inactivo);

        var resultado = servicio.desactivar(USUARIO_ID, ADMIN_ID);

        assertEquals(EstadoUsuario.INACTIVO, resultado.estado());
        verify(reservaCorreoDao).liberar(20L);
        verify(usuarioDao).actualizarEstadoPorId(USUARIO_ID, EstadoUsuario.INACTIVO);
    }

    @Test
    void reactivarDevuelveLaCuentaAPendienteHastaRevalidarFirebase() {
        Usuario inactivo = usuario(EstadoUsuario.INACTIVO);
        Usuario pendiente = usuario(EstadoUsuario.PENDIENTE);
        when(usuarioDao.buscarPorIdParaActualizar(USUARIO_ID)).thenReturn(Optional.of(inactivo));
        when(eliminacionDao.existeSolicitud(USUARIO_ID)).thenReturn(false);
        when(usuarioDao.actualizarEstadoPorId(USUARIO_ID, EstadoUsuario.PENDIENTE))
                .thenReturn(pendiente);

        var resultado = servicio.reactivar(USUARIO_ID);

        assertEquals(EstadoUsuario.PENDIENTE, resultado.estado());
    }

    @Test
    void impideQueUnAdministradorSeDesactiveASiMismo() {
        assertThrows(CitasException.class, () -> servicio.desactivar(ADMIN_ID, ADMIN_ID));

        verifyNoInteractions(usuarioDao, reservaCorreoDao);
    }

    @Test
    void noReactivaUnaCuentaQueNoEstaInactiva() {
        when(usuarioDao.buscarPorIdParaActualizar(USUARIO_ID))
                .thenReturn(Optional.of(usuario(EstadoUsuario.ACTIVO)));

        assertThrows(CitasException.class, () -> servicio.reactivar(USUARIO_ID));

        verify(usuarioDao, never()).actualizarEstadoPorId(USUARIO_ID, EstadoUsuario.PENDIENTE);
    }

    @Test
    void noReactivaUnaCuentaConUnaSolicitudDeEliminacionPendiente() {
        when(usuarioDao.buscarPorIdParaActualizar(USUARIO_ID))
                .thenReturn(Optional.of(usuario(EstadoUsuario.INACTIVO)));
        when(eliminacionDao.existeSolicitud(USUARIO_ID)).thenReturn(true);

        assertThrows(CitasException.class, () -> servicio.reactivar(USUARIO_ID));

        verify(usuarioDao, never()).actualizarEstadoPorId(USUARIO_ID, EstadoUsuario.PENDIENTE);
    }

    private Usuario usuario(EstadoUsuario estado) {
        return new Usuario(
                USUARIO_ID,
                FIREBASE_UID,
                "Cliente",
                "Prueba",
                EMAIL,
                "600000001",
                Rol.CLIENTE,
                estado,
                LocalDateTime.of(2026, 1, 1, 0, 0));
    }
}
