package es.hair.backend.auth.dto;

import java.util.List;

public record PaginaUsuariosAdminResponse(
        List<UsuarioAdminResponse> content,
        int page,
        int size,
        long totalElements,
        long totalPages
) {
}
