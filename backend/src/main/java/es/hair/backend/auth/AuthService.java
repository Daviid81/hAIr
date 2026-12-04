package es.hair.backend.auth;

import es.hair.backend.auth.dto.UsuarioDto;
import es.hair.backend.auth.exception.UsuarioDuplicadoException;
import es.hair.backend.auth.exception.UsuarioInactivoException;
import es.hair.backend.auth.security.UsuarioAutenticado;
import org.springframework.stereotype.Service;

import java.util.Locale;

@Service
public class AuthService {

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
            return new String[]{"Usuario", ""};
        }
        int separador = nombreCompleto.indexOf(' ');
        if (separador < 0) {
            return new String[]{nombreCompleto, ""};
        }
        return new String[]{nombreCompleto.substring(0, separador),
                nombreCompleto.substring(separador + 1).trim()};
    }

    private String normalizarEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
