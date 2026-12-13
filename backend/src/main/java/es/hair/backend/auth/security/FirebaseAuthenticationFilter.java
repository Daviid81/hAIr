package es.hair.backend.auth.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.firebase.auth.AuthErrorCode;
import com.google.firebase.auth.FirebaseAuthException;
import es.hair.backend.auth.AuthService;
import es.hair.backend.auth.EstadoUsuario;
import es.hair.backend.auth.FirebaseTokenVerifier;
import es.hair.backend.auth.ReservaCorreoDao;
import es.hair.backend.auth.exception.RepositorioException;
import es.hair.backend.auth.exception.ReservaCorreoExpiradaException;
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
                if (usuario.estado() == EstadoUsuario.PENDIENTE && !esActualizacionPerfil(request)) {
                    escribirError(response, HttpServletResponse.SC_FORBIDDEN,
                            "El correo de Firebase debe estar verificado para acceder.");
                    return;
                }
                var authentication = new UsernamePasswordAuthenticationToken(
                        usuario, null, List.of(new SimpleGrantedAuthority("ROLE_" + usuario.rol().name())));
                SecurityContextHolder.getContext().setAuthentication(authentication);
            } catch (FirebaseTokenVerifier.FirebaseAuthNoConfiguradoException e) {
                log.error("Firebase Admin no está configurado; no se puede verificar el ID token en {}",
                        request.getRequestURI(), e);
                escribirError(response, HttpServletResponse.SC_SERVICE_UNAVAILABLE,
                        "Firebase Admin no está configurado en el backend.");
                return;
            } catch (FirebaseAuthException e) {
                if (e.getAuthErrorCode() == AuthErrorCode.CERTIFICATE_FETCH_FAILED) {
                    log.error("No se pudieron obtener los certificados públicos de Firebase en {}: {}",
                            request.getRequestURI(), e.getMessage());
                    escribirError(response, HttpServletResponse.SC_SERVICE_UNAVAILABLE,
                            "No se pudo contactar con Firebase para verificar el token.");
                } else {
                    log.warn("Firebase rechazó el ID token en {}: {}",
                            request.getRequestURI(), e.getMessage());
                    escribirError(response, HttpServletResponse.SC_UNAUTHORIZED,
                            "El token de Firebase no es válido, ha caducado o ha sido revocado.");
                }
                return;
            } catch (IllegalArgumentException e) {
                log.warn("El ID token de Firebase no contiene una identidad válida en {}: {}",
                        request.getRequestURI(), e.getMessage());
                escribirError(response, HttpServletResponse.SC_UNAUTHORIZED,
                        "El token de Firebase no contiene una identidad válida.");
                return;
            } catch (UsuarioInactivoException e) {
                log.warn("La cuenta autenticada está inactiva para {}", request.getRequestURI());
                escribirError(response, HttpServletResponse.SC_FORBIDDEN,
                        "La cuenta de usuario está inactiva.");
                return;
            } catch (UsuarioDuplicadoException e) {
                log.warn("No se pudo vincular la cuenta Firebase con un usuario existente en {}",
                        request.getRequestURI());
                escribirError(response, HttpServletResponse.SC_CONFLICT,
                        "El correo ya está asociado a otra cuenta de Firebase.");
                return;
            } catch (ReservaCorreoDao.ConflictoReservaCorreoException e) {
                log.warn("El correo autenticado ya tiene una reserva activa en {}",
                        request.getRequestURI());
                escribirError(response, HttpServletResponse.SC_CONFLICT,
                        "La reserva de correo entra en conflicto con una operación anterior.");
                return;
            } catch (ReservaCorreoExpiradaException e) {
                log.warn("La reserva de correo expiró en {}", request.getRequestURI());
                escribirError(response, HttpServletResponse.SC_GONE, e.getMessage());
                return;
            } catch (RepositorioException e) {
                log.error("No se pudo sincronizar el usuario autenticado en {}",
                        request.getRequestURI(), e);
                escribirError(response, HttpServletResponse.SC_INTERNAL_SERVER_ERROR,
                        "No se pudo completar la autenticación.");
                return;
            }
        }
        filterChain.doFilter(request, response);
    }

    private boolean esActualizacionPerfil(HttpServletRequest request) {
        return "PATCH".equals(request.getMethod()) && "/api/auth/me".equals(request.getRequestURI());
    }

    private void escribirError(HttpServletResponse response, int status, String mensaje) throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getOutputStream(), Map.of("mensaje", mensaje));
    }
}
