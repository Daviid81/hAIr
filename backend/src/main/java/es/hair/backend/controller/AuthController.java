package es.hair.backend.controller;

import es.hair.backend.auth.AuthService;
import es.hair.backend.auth.dto.UsuarioDto;
import es.hair.backend.auth.security.UsuarioAutenticado;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService auth;

    public AuthController(AuthService auth) {
        this.auth = auth;
    }

    @GetMapping("/me")
    public UsuarioDto me(@AuthenticationPrincipal UsuarioAutenticado autenticado) {
        return auth.usuarioActual(autenticado);
    }
}
