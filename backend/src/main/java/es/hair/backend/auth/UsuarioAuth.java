package es.hair.backend.auth;

public record UsuarioAuth(
        long id,
        String nombre,
        String apellidos,
        String email,
        String passwordHash,
        String googleSub,
        String rol,
        boolean activo
) {
}
