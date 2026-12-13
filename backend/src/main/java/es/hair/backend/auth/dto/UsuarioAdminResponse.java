package es.hair.backend.auth.dto;

import es.hair.backend.auth.EstadoUsuario;
import es.hair.backend.auth.Usuario;

public record UsuarioAdminResponse(
        Long id,
        String nombre,
        String apellidos,
        String email,
        String telefono,
        EstadoUsuario estado
) {

    public static UsuarioAdminResponse desde(Usuario usuario) {
        return new UsuarioAdminResponse(
                usuario.id(),
                usuario.nombre(),
                usuario.apellidos(),
                usuario.email(),
                usuario.telefono(),
                usuario.estado());
    }
}
