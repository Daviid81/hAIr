package es.hair.backend.auth.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.firebase.auth.AuthErrorCode;
import com.google.firebase.auth.FirebaseAuthException;
import es.hair.backend.auth.AuthService;
import es.hair.backend.auth.EstadoUsuario;
import es.hair.backend.auth.FirebaseIdentity;
import es.hair.backend.auth.ReservaCorreoDao;
import es.hair.backend.auth.Rol;
import es.hair.backend.auth.FirebaseTokenVerifier;
import es.hair.backend.auth.exception.ReservaCorreoExpiradaException;
import es.hair.backend.auth.security.UsuarioAutenticado;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockFilterChain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class FirebaseAuthenticationFilterTest {

    @Test
    void usuarioPendienteRecibeProhibidoAntesDeLlegarAlControlador() throws Exception {
        FirebaseTokenVerifier verifier = mock(FirebaseTokenVerifier.class);
        AuthService authService = mock(AuthService.class);
        FirebaseIdentity identity = new FirebaseIdentity("uid", "persona@example.com", "Persona", false);
        when(verifier.verificar("token")).thenReturn(identity);
        when(authService.autenticar(identity)).thenReturn(
                new UsuarioAutenticado(1L, identity.email(), Rol.CLIENTE, EstadoUsuario.PENDIENTE));
        FirebaseAuthenticationFilter filter =
                new FirebaseAuthenticationFilter(verifier, authService, new ObjectMapper());
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRequestURI("/api/auth/me");
        request.addHeader("Authorization", "Bearer token");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = new MockFilterChain();

        filter.doFilterInternal(request, response, chain);

        assertEquals(403, response.getStatus());
        assertTrue(response.getContentAsString().contains("debe estar verificado"));
    }

    @Test
    void conflictoDeReservaDeCorreoDevuelveConflictDesdeElFiltro() throws Exception {
        FirebaseTokenVerifier verifier = mock(FirebaseTokenVerifier.class);
        AuthService authService = mock(AuthService.class);
        FirebaseIdentity identity = new FirebaseIdentity("uid", "persona@example.com", "Persona", false);
        when(verifier.verificar("token")).thenReturn(identity);
        when(authService.autenticar(identity)).thenThrow(
                new ReservaCorreoDao.ConflictoReservaCorreoException("correo ocupado"));
        FirebaseAuthenticationFilter filter =
                new FirebaseAuthenticationFilter(verifier, authService, new ObjectMapper());
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRequestURI("/api/auth/me");
        request.addHeader("Authorization", "Bearer token");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilterInternal(request, response, new MockFilterChain());

        assertEquals(409, response.getStatus());
        assertTrue(response.getContentAsString().contains("conflicto"));
    }

    @Test
    void reservaDeCorreoExpiradaDevuelveGoneDesdeElFiltro() throws Exception {
        FirebaseTokenVerifier verifier = mock(FirebaseTokenVerifier.class);
        AuthService authService = mock(AuthService.class);
        FirebaseIdentity identity = new FirebaseIdentity("uid", "persona@example.com", "Persona", false);
        when(verifier.verificar("token")).thenReturn(identity);
        when(authService.autenticar(identity)).thenThrow(new ReservaCorreoExpiradaException());
        FirebaseAuthenticationFilter filter =
                new FirebaseAuthenticationFilter(verifier, authService, new ObjectMapper());
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRequestURI("/api/auth/me");
        request.addHeader("Authorization", "Bearer token");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilterInternal(request, response, new MockFilterChain());

        assertEquals(410, response.getStatus());
        assertTrue(response.getContentAsString().contains("ha expirado"));
    }

    @Test
    void tokenSinIdentidadDevuelveErrorDeAutenticacionExplicito() throws Exception {
        FirebaseTokenVerifier verifier = mock(FirebaseTokenVerifier.class);
        AuthService authService = mock(AuthService.class);
        when(verifier.verificar("token-invalido"))
                .thenThrow(new IllegalArgumentException("El token no contiene correo."));
        FirebaseAuthenticationFilter filter =
                new FirebaseAuthenticationFilter(verifier, authService, new ObjectMapper());
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRequestURI("/api/auth/me");
        request.addHeader("Authorization", "Bearer token-invalido");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = new MockFilterChain();

        filter.doFilterInternal(request, response, chain);

        assertEquals(401, response.getStatus());
        assertTrue(response.getContentAsString().contains("identidad válida"));
    }

    @Test
    void falloAlDescargarCertificadosDevuelveServicioNoDisponible() throws Exception {
        FirebaseTokenVerifier verifier = mock(FirebaseTokenVerifier.class);
        AuthService authService = mock(AuthService.class);
        FirebaseAuthException error = mock(FirebaseAuthException.class);
        when(error.getAuthErrorCode()).thenReturn(AuthErrorCode.CERTIFICATE_FETCH_FAILED);
        when(error.getMessage()).thenReturn("Not in GZIP format");
        when(verifier.verificar("token")).thenThrow(error);
        FirebaseAuthenticationFilter filter =
                new FirebaseAuthenticationFilter(verifier, authService, new ObjectMapper());
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRequestURI("/api/auth/me");
        request.addHeader("Authorization", "Bearer token");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = new MockFilterChain();

        filter.doFilterInternal(request, response, chain);

        assertEquals(503, response.getStatus());
        assertTrue(response.getContentAsString().contains("contactar con Firebase"));
    }
}
