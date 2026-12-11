package es.hair.backend.auth;

import es.hair.backend.auth.security.UsuarioAutenticado;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private UsuarioDao usuarios;

    private AuthService authService;

    @BeforeEach
    void setUp() {
        authService = new AuthService(usuarios);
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

        assertEquals(new UsuarioAutenticado(
                        2L, identity.email(), Rol.CLIENTE, EstadoUsuario.PENDIENTE),
                authService.autenticar(identity));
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

        assertEquals(new UsuarioAutenticado(3L, identity.email(), Rol.CLIENTE, EstadoUsuario.ACTIVO),
                authService.autenticar(identity));
    }

    private void sincronizarNuevoUsuario(FirebaseIdentity identity, String expectedName, String expectedSurname) {
        when(usuarios.buscarPorFirebaseUid(identity.uid())).thenReturn(Optional.empty());
        when(usuarios.buscarPorEmail(identity.email())).thenReturn(Optional.empty());
        when(usuarios.crearDesdeFirebase(
                identity.uid(), expectedName, expectedSurname, identity.email(), EstadoUsuario.ACTIVO))
                .thenReturn(new Usuario(1L, identity.uid(), expectedName, expectedSurname, identity.email(),
                        null, Rol.CLIENTE, EstadoUsuario.ACTIVO, null));

        assertEquals(new UsuarioAutenticado(1L, identity.email(), Rol.CLIENTE, EstadoUsuario.ACTIVO),
                authService.autenticar(identity));
        verify(usuarios).crearDesdeFirebase(
                identity.uid(), expectedName, expectedSurname, identity.email(), EstadoUsuario.ACTIVO);
    }
}
