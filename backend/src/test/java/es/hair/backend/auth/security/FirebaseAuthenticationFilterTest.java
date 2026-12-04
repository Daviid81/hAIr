package es.hair.backend.auth.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.firebase.auth.AuthErrorCode;
import com.google.firebase.auth.FirebaseAuthException;
import es.hair.backend.auth.AuthService;
import es.hair.backend.auth.FirebaseTokenVerifier;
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
