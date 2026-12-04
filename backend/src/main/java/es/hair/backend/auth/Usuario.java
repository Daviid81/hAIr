package es.hair.backend.auth;

import java.time.LocalDateTime;

public record Usuario(
        long id,
        String firebaseUid,
        String nombre,
        String apellidos,
        String email,
        String telefono,
        Rol rol,
        boolean activo,
        LocalDateTime createdAt) {
}
