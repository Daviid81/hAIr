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
        sincronizarNuevoUsuario(new FirebaseIdentity("uid-1", "persona@example.com", null),
                "Usuario", "Sin especificar");
    }

    @Test
    void completaApellidosCuandoFirebaseSoloProporcionaUnNombre() {
        sincronizarNuevoUsuario(new FirebaseIdentity("uid-2", "persona@example.com", "Madonna"),
                "Madonna", "Sin especificar");
    }

    private void sincronizarNuevoUsuario(FirebaseIdentity identity, String expectedName, String expectedSurname) {
        when(usuarios.buscarPorFirebaseUid(identity.uid())).thenReturn(Optional.empty());
        when(usuarios.buscarPorEmail(identity.email())).thenReturn(Optional.empty());
        when(usuarios.crearDesdeFirebase(
                identity.uid(), expectedName, expectedSurname, identity.email()))
                .thenReturn(new Usuario(1, identity.uid(), expectedName, expectedSurname, identity.email(),
                        null, Rol.CLIENTE, true, null));

        assertEquals(new UsuarioAutenticado(1, identity.email(), Rol.CLIENTE),
                authService.autenticar(identity));
        verify(usuarios).crearDesdeFirebase(identity.uid(), expectedName, expectedSurname, identity.email());
    }
}
