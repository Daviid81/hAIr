package es.hair.backend.auth;

import com.google.auth.oauth2.GoogleCredentials;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.auth.AuthErrorCode;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthException;
import com.google.firebase.auth.FirebaseToken;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.Map;

@Component
public class FirebaseTokenVerifier {

    private static final String APP_NAME = "hair";
    private final FirebaseAuth firebaseAuth;

    public FirebaseTokenVerifier(@Value("${firebase.project-id:}") String projectId) throws IOException {
        if (projectId.isBlank()) {
            firebaseAuth = null;
            return;
        }

        FirebaseOptions options = FirebaseOptions.builder()
                .setCredentials(GoogleCredentials.getApplicationDefault())
                .setProjectId(projectId)
                .build();
        FirebaseApp app = FirebaseApp.getApps().stream()
                .filter(existing -> APP_NAME.equals(existing.getName()))
                .findFirst()
                .orElseGet(() -> FirebaseApp.initializeApp(options, APP_NAME));
        firebaseAuth = FirebaseAuth.getInstance(app);
    }

    public FirebaseIdentity verificar(String idToken) throws FirebaseAuthException {
        if (firebaseAuth == null) {
            throw new FirebaseAuthNoConfiguradoException();
        }

        FirebaseToken token = firebaseAuth.verifyIdToken(idToken, true);
        Map<String, Object> claims = token.getClaims();
        Object email = claims.get("email");
        Object name = claims.get("name");
        Object emailVerified = claims.get("email_verified");
        if (token.getUid().isBlank() || !(email instanceof String emailValue) || emailValue.isBlank()) {
            throw new IllegalArgumentException("El ID token no contiene uid y correo válidos.");
        }
        return new FirebaseIdentity(
                token.getUid(),
                emailValue,
                name instanceof String value ? value : "",
                Boolean.TRUE.equals(emailVerified));
    }

    public void eliminarUsuario(String firebaseUid) throws FirebaseAuthException {
        if (firebaseUid == null || firebaseUid.isBlank()) {
            throw new IllegalArgumentException("El UID de Firebase es obligatorio");
        }
        if (firebaseAuth == null) {
            throw new FirebaseAuthNoConfiguradoException();
        }
        try {
            firebaseAuth.deleteUser(firebaseUid);
        } catch (FirebaseAuthException e) {
            if (e.getAuthErrorCode() != AuthErrorCode.USER_NOT_FOUND) {
                throw e;
            }
        }
    }

    public static class FirebaseAuthNoConfiguradoException extends RuntimeException {
        public FirebaseAuthNoConfiguradoException() {
            super("Firebase Admin no está configurado.");
        }
    }
}
