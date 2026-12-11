package es.hair.backend.auth.security;

import es.hair.backend.auth.Rol;
import es.hair.backend.auth.EstadoUsuario;

public record UsuarioAutenticado(Long id, String email, Rol rol, EstadoUsuario estado) {
}
