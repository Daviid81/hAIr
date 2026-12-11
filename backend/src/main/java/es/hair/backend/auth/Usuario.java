package es.hair.backend.auth;

import java.time.LocalDateTime;

public record Usuario(
        Long id,
        String firebaseUid,
        String nombre,
        String apellidos,
        String email,
        String telefono,
        Rol rol,
        EstadoUsuario estado,
        LocalDateTime createdAt) {

    public boolean activo() {
        return estado == EstadoUsuario.ACTIVO;
    }
}
