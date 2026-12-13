package es.hair.backend.auth;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class UsuarioEliminacionServiceTest {

    private static final Long USUARIO_ID = 8L;

    private UsuarioDao usuarioDao;
    private ReservaCorreoDao reservaCorreoDao;
    private UsuarioEliminacionDao eliminacionDao;
    private UsuarioEliminacionService servicio;

    @BeforeEach
    void prepararServicio() {
        usuarioDao = mock(UsuarioDao.class);
        reservaCorreoDao = mock(ReservaCorreoDao.class);
        eliminacionDao = mock(UsuarioEliminacionDao.class);
        servicio = new UsuarioEliminacionService(usuarioDao, reservaCorreoDao, eliminacionDao);
    }

    @Test
    void bloqueaLaCuentaLiberaElCorreoYEncolaLaEliminacionFirebaseEnLaMismaSolicitud() {
        Usuario activo = usuario(EstadoUsuario.ACTIVO);
        when(usuarioDao.buscarPorId(USUARIO_ID)).thenReturn(Optional.of(activo));
        when(reservaCorreoDao.buscarReservaActiva(USUARIO_ID, activo.email()))
                .thenReturn(Optional.of(new ReservaCorreoDao.ReservaCorreo(
                        20L,
                        activo.email(),
                        activo.firebaseUid(),
                        USUARIO_ID,
                        "key",
                        EstadoReservaCorreo.RESERVADO,
                        LocalDateTime.now())));
        when(usuarioDao.buscarPorIdParaActualizar(USUARIO_ID)).thenReturn(Optional.of(activo));
        when(eliminacionDao.crearSolicitud(USUARIO_ID, activo.firebaseUid())).thenReturn(31L);

        var resultado = servicio.solicitar(USUARIO_ID);

        assertEquals(31L, resultado.id());
        assertEquals("PENDIENTE", resultado.estado());
        verify(reservaCorreoDao).liberar(20L);
        verify(usuarioDao).actualizarEstadoPorId(USUARIO_ID, EstadoUsuario.INACTIVO);
        verify(eliminacionDao).crearSolicitud(USUARIO_ID, activo.firebaseUid());
    }

    @Test
    void permiteEncolarLaEliminacionDeUnaCuentaPendienteSinReservaDeCorreo() {
        Usuario pendiente = usuario(EstadoUsuario.PENDIENTE);
        when(usuarioDao.buscarPorId(USUARIO_ID)).thenReturn(Optional.of(pendiente));
        when(reservaCorreoDao.buscarReservaActiva(USUARIO_ID, pendiente.email()))
                .thenReturn(Optional.empty());
        when(usuarioDao.buscarPorIdParaActualizar(USUARIO_ID)).thenReturn(Optional.of(pendiente));
        when(eliminacionDao.crearSolicitud(USUARIO_ID, pendiente.firebaseUid())).thenReturn(32L);

        var resultado = servicio.solicitar(USUARIO_ID);

        assertEquals(32L, resultado.id());
        verify(usuarioDao).actualizarEstadoPorId(USUARIO_ID, EstadoUsuario.INACTIVO);
        verify(eliminacionDao).crearSolicitud(USUARIO_ID, pendiente.firebaseUid());
    }

    private Usuario usuario(EstadoUsuario estado) {
        return new Usuario(
                USUARIO_ID,
                "firebase-uid",
                "Cliente",
                "Prueba",
                "cliente@example.invalid",
                "600000001",
                Rol.CLIENTE,
                estado,
                LocalDateTime.of(2026, 1, 1, 0, 0));
    }
}
