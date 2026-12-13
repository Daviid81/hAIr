package es.hair.backend.auth.controller;

import es.hair.backend.auth.AuthService;
import es.hair.backend.auth.Rol;
import es.hair.backend.auth.UsuarioEliminacionService;
import es.hair.backend.auth.dto.ActualizarPerfilRequest;
import es.hair.backend.auth.dto.SolicitudEliminacionResponse;
import es.hair.backend.auth.dto.UsuarioDto;
import es.hair.backend.auth.security.UsuarioAutenticado;
import es.hair.backend.citas.CitasException;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService auth;
    private final UsuarioEliminacionService eliminacion;

    public AuthController(AuthService auth, UsuarioEliminacionService eliminacion) {
        this.auth = auth;
        this.eliminacion = eliminacion;
    }

    @GetMapping("/me")
    public UsuarioDto me(@AuthenticationPrincipal UsuarioAutenticado autenticado) {
        return auth.usuarioActual(autenticado);
    }

    @PatchMapping("/me")
    public UsuarioDto actualizarPerfil(
            @AuthenticationPrincipal UsuarioAutenticado autenticado,
            @Valid @RequestBody ActualizarPerfilRequest solicitud) {
        return auth.actualizarPerfil(autenticado, solicitud);
    }

    @DeleteMapping("/cuenta")
    public ResponseEntity<SolicitudEliminacionResponse> solicitarEliminacion(
            @AuthenticationPrincipal UsuarioAutenticado autenticado) {
        if (autenticado.rol() == Rol.ADMIN) {
            throw new CitasException(HttpStatus.BAD_REQUEST,
                    "Un administrador debe solicitar la eliminación mediante otro administrador.");
        }
        return ResponseEntity.accepted().body(eliminacion.solicitar(autenticado.id()));
    }
}
