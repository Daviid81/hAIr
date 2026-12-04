package es.hair.backend.auth;

import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdTokenVerifier;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.jackson2.JacksonFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.List;
import java.util.Locale;

@Service
public class AuthService {

    private final UsuarioDao usuarioDao;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final String googleClientId;

    public AuthService(
            UsuarioDao usuarioDao,
            PasswordEncoder passwordEncoder,
            JwtService jwtService,
            @Value("${app.google.client-id:}") String googleClientId) {
        this.usuarioDao = usuarioDao;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.googleClientId = googleClientId;
    }

    public AuthResult login(String email, String password) {
        UsuarioAuth usuario = usuarioDao.findByEmail(normalizeEmail(email))
                .filter(UsuarioAuth::activo)
                .filter(user -> user.passwordHash() != null
                        && password.getBytes(StandardCharsets.UTF_8).length <= 72
                        && passwordEncoder.matches(password, user.passwordHash()))
                .orElseThrow(() -> new BadCredentialsException("Correo o contraseña incorrectos."));
        return createResult(usuario);
    }

    public UsuarioPublico currentUser(String userId) {
        long id;
        try {
            id = Long.parseLong(userId);
        } catch (NumberFormatException exception) {
            throw new BadCredentialsException("La sesión no es válida.", exception);
        }

        UsuarioAuth usuario = usuarioDao.findById(id)
                .filter(UsuarioAuth::activo)
                .orElseThrow(() -> new BadCredentialsException("La sesión no es válida."));
        return toPublicUser(usuario);
    }

    public AuthResult loginWithGoogle(String credential) {
        if (googleClientId.isBlank()) {
            throw new IllegalStateException(
                    "Falta GOOGLE_CLIENT_ID. Configura el mismo ID de cliente en backend/.env y frontend/.env.");
        }

        GoogleIdToken.Payload payload = verifyGoogleCredential(credential);
        String googleSub = payload.getSubject();
        if (googleSub == null || googleSub.isBlank()) {
            throw new BadCredentialsException("La credencial de Google no es válida.");
        }
        String email = payload.getEmail();
        String nombre = stringClaim(payload, "given_name");
        String apellidos = stringClaim(payload, "family_name");

        UsuarioAuth usuario = usuarioDao.findByGoogleSub(googleSub)
                .orElseGet(() -> findOrCreateGoogleUser(
                        googleSub, email, nombre, apellidos));

        if (!usuario.activo()) {
            throw new BadCredentialsException("La cuenta está desactivada.");
        }
        return createResult(usuario);
    }

    private GoogleIdToken.Payload verifyGoogleCredential(String credential) {
        try {
            GoogleIdTokenVerifier verifier = new GoogleIdTokenVerifier.Builder(
                    new NetHttpTransport(),
                    JacksonFactory.getDefaultInstance())
                    .setAudience(List.of(googleClientId))
                    .build();
            GoogleIdToken token = verifier.verify(credential);
            if (token == null
                    || !Boolean.TRUE.equals(token.getPayload().getEmailVerified())
                    || token.getPayload().getEmail() == null
                    || token.getPayload().getEmail().isBlank()) {
                throw new BadCredentialsException("La credencial de Google no es válida.");
            }
            return token.getPayload();
        } catch (GeneralSecurityException | IOException exception) {
            throw new BadCredentialsException("No se pudo verificar la cuenta de Google.", exception);
        }
    }

    private UsuarioAuth findOrCreateGoogleUser(
            String googleSub, String email, String nombre, String apellidos) {
        String normalizedEmail = normalizeEmail(email);
        UsuarioAuth existing = usuarioDao.findByEmail(normalizedEmail).orElse(null);
        if (existing == null) {
            int atIndex = normalizedEmail.indexOf('@');
            String nombreUsuario = nombre;
            if (nombreUsuario.isBlank()) {
                nombreUsuario = atIndex > 0
                        ? normalizedEmail.substring(0, atIndex)
                        : normalizedEmail;
            }
            return usuarioDao.createGoogleUser(
                    nombreUsuario, apellidos, normalizedEmail, googleSub);
        }

        if (!existing.activo()) {
            throw new BadCredentialsException("La cuenta está desactivada.");
        }
        if (existing.googleSub() != null && !existing.googleSub().equals(googleSub)) {
            throw new BadCredentialsException(
                    "Este correo ya está asociado a otra cuenta de Google.");
        }
        if (existing.googleSub() == null) {
            usuarioDao.linkGoogleAccount(existing.id(), googleSub);
            return usuarioDao.findByGoogleSub(googleSub)
                    .orElseThrow(() -> new BadCredentialsException(
                            "No se pudo asociar la cuenta de Google."));
        }
        return existing;
    }

    private static String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private AuthResult createResult(UsuarioAuth usuario) {
        return new AuthResult(jwtService.createToken(usuario), toPublicUser(usuario));
    }

    private static UsuarioPublico toPublicUser(UsuarioAuth usuario) {
        return new UsuarioPublico(
                usuario.id(), usuario.nombre(), usuario.apellidos(), usuario.email(), usuario.rol());
    }

    private static String stringClaim(GoogleIdToken.Payload payload, String claimName) {
        Object value = payload.get(claimName);
        return value instanceof String text ? text : "";
    }

    public record AuthResult(String token, UsuarioPublico usuario) {
    }

    public record UsuarioPublico(long id, String nombre, String apellidos, String email, String rol) {
    }
}
