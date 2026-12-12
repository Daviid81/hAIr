package es.hair.backend.auth;

import es.hair.backend.auth.exception.RepositorioException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.jdbc.core.JdbcTemplate;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class UsuarioDaoTest {

    @Mock
    private JdbcTemplate jdbcTemplate;

    @Test
    void rechazaCorreosNulosVaciosOConEspaciosEnLosExtremosSinNormalizarlos() {
        UsuarioDao dao = new UsuarioDao(jdbcTemplate);
        String[] invalidos = {null, "", " usuario@example.com", "usuario@example.com ",
                "\u00a0usuario@example.com", "usuario@example.com\u00a0"};

        for (String email : invalidos) {
            assertThrows(IllegalArgumentException.class, () -> dao.buscarPorEmail(email));
            assertThrows(IllegalArgumentException.class, () -> dao.crearDesdeFirebase(
                    "firebase-uid", "Nombre", "Apellido", email, EstadoUsuario.ACTIVO));
            assertThrows(IllegalArgumentException.class, () -> dao.actualizarIdentidad(
                    "firebase-uid", email, EstadoUsuario.ACTIVO));
        }

        verifyNoInteractions(jdbcTemplate);
    }

    @Test
    void actualizarIdentidadExigeQueSeActualiceExactamenteUnaFila() {
        UsuarioDao dao = new UsuarioDao(jdbcTemplate);

        assertThrows(RepositorioException.class, () -> dao.actualizarIdentidad(
                "firebase-uid", "Usuario@Example.COM", EstadoUsuario.ACTIVO));

        verify(jdbcTemplate).update(
                eq("""
                        UPDATE usuario
                        SET email = ?, estado = ?
                        WHERE firebase_uid = ? AND estado <> 'INACTIVO'
                        """),
                eq("Usuario@Example.COM"), eq("ACTIVO"), eq("firebase-uid"));
    }

    @Test
    void actualizarEstadoExigeQueSeActualiceExactamenteUnaFila() {
        UsuarioDao dao = new UsuarioDao(jdbcTemplate);

        assertThrows(RepositorioException.class,
                () -> dao.actualizarEstado("firebase-uid", EstadoUsuario.ACTIVO));

        verify(jdbcTemplate).update(
                eq("""
                        UPDATE usuario SET estado = ?
                        WHERE firebase_uid = ? AND estado <> 'INACTIVO'
                        """),
                eq("ACTIVO"), eq("firebase-uid"));
    }
}
