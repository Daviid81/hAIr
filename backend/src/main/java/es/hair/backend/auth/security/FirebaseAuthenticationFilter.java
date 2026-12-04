package es.hair.backend.auth.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.firebase.auth.FirebaseAuthException;
import es.hair.backend.auth.AuthService;
import es.hair.backend.auth.FirebaseTokenVerifier;
import es.hair.backend.auth.exception.RepositorioException;
import es.hair.backend.auth.exception.UsuarioDuplicadoException;
import es.hair.backend.auth.exception.UsuarioInactivoException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.Map;

public class FirebaseAuthenticationFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(FirebaseAuthenticationFilter.class);

    private final FirebaseTokenVerifier tokenVerifier;
    private final AuthService authService;
    private final ObjectMapper objectMapper;

    public FirebaseAuthenticationFilter(FirebaseTokenVerifier tokenVerifier, AuthService authService,
                                        ObjectMapper objectMapper) {
        this.tokenVerifier = tokenVerifier;
        this.authService = authService;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            try {
                var identity = tokenVerifier.verificar(header.substring(7).trim());
                UsuarioAutenticado usuario = authService.autenticar(identity);
                var authentication = new UsernamePasswordAuthenticationToken(
                        usuario, null, List.of(new SimpleGrantedAuthority("ROLE_" + usuario.rol().name())));
                SecurityContextHolder.getContext().setAuthentication(authentication);
            } catch (FirebaseTokenVerifier.FirebaseAuthNoConfiguradoException e) {
                escribirError(response, HttpServletResponse.SC_SERVICE_UNAVAILABLE,
                        "Firebase Admin no está configurado en el backend.");
                return;
            } catch (FirebaseAuthException | IllegalArgumentException | UsuarioInactivoException e) {
                SecurityContextHolder.clearContext();
            } catch (UsuarioDuplicadoException e) {
                escribirError(response, HttpServletResponse.SC_CONFLICT,
                        "El correo ya está asociado a otra cuenta de Firebase.");
                return;
            } catch (RepositorioException e) {
                log.error("No se pudo sincronizar el usuario autenticado", e);
                escribirError(response, HttpServletResponse.SC_INTERNAL_SERVER_ERROR,
                        "No se pudo completar la autenticación.");
                return;
            }
        }
        filterChain.doFilter(request, response);
    }

    private void escribirError(HttpServletResponse response, int status, String mensaje) throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getOutputStream(), Map.of("mensaje", mensaje));
    }
}
