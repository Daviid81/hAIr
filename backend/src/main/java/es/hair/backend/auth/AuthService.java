package es.hair.backend.auth;

import es.hair.backend.auth.dto.UsuarioDto;
import es.hair.backend.auth.exception.UsuarioDuplicadoException;
import es.hair.backend.auth.exception.UsuarioInactivoException;
import es.hair.backend.auth.security.UsuarioAutenticado;
import org.springframework.stereotype.Service;

import java.util.Locale;

@Service
public class AuthService {

    private static final String DEFAULT_NAME = "Usuario";
    private static final String DEFAULT_SURNAME = "Sin especificar";

    private final UsuarioDao usuarios;

    public AuthService(UsuarioDao usuarios) {
        this.usuarios = usuarios;
    }

    public UsuarioAutenticado autenticar(FirebaseIdentity identity) {
        String email = normalizarEmail(identity.email());
        Usuario usuario = usuarios.buscarPorFirebaseUid(identity.uid()).orElse(null);
 
        if (usuario == null) {
            if (usuarios.buscarPorEmail(email).isPresent()) {
                throw new UsuarioDuplicadoException();
            }
            String[] nombre = separarNombre(identity.displayName());
            try {
                usuario = usuarios.crearDesdeFirebase(identity.uid(), nombre[0], nombre[1], email);
            } catch (UsuarioDuplicadoException e) {
                usuario = usuarios.buscarPorFirebaseUid(identity.uid()).orElseThrow(() -> e);
            }
        } else if (!usuario.email().equals(email)) {
            usuario = usuarios.actualizarEmail(identity.uid(), email);
        }
        if (!usuario.activo()) {
            throw new UsuarioInactivoException();
        }
        return new UsuarioAutenticado(usuario.id(), usuario.email(), usuario.rol());
    }

    public UsuarioDto usuarioActual(UsuarioAutenticado autenticado) {
        Usuario usuario = usuarios.buscarPorId(autenticado.id())
                .filter(Usuario::activo)
                .orElseThrow(UsuarioInactivoException::new);
        return UsuarioDto.desde(usuario);
    }

    private String[] separarNombre(String displayName) {
        String nombreCompleto = displayName == null ? "" : displayName.trim();
        if (nombreCompleto.isBlank()) {
            return new String[]{DEFAULT_NAME, DEFAULT_SURNAME};
        }
        int separador = nombreCompleto.indexOf(' ');
        if (separador < 0) {
            return new String[]{nombreCompleto, DEFAULT_SURNAME};
        }
        String nombre = nombreCompleto.substring(0, separador).trim();
        String apellidos = nombreCompleto.substring(separador + 1).trim();
        return new String[]{
                nombre.isBlank() ? DEFAULT_NAME : nombre,
                apellidos.isBlank() ? DEFAULT_SURNAME : apellidos
        };
    }

    private String normalizarEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
