package es.hair.backend.auth;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;

@Service
public class JwtService {

    private final String secret;
    private final long validityHours;

    public JwtService(
            @Value("${app.jwt.secret:}") String secret,
            @Value("${app.jwt.horas-validez:8}") long validityHours) {
        this.secret = secret;
        this.validityHours = validityHours;
    }

    public String createToken(UsuarioAuth usuario) {
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(Long.toString(usuario.id()))
                .claim("email", usuario.email())
                .claim("rol", usuario.rol())
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(validityHours * 3600)))
                .signWith(signingKey(), Jwts.SIG.HS256)
                .compact();
    }

    public Claims parseToken(String token) {
        return Jwts.parser()
                .verifyWith(signingKey())
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    private SecretKey signingKey() {
        byte[] keyBytes = secret.getBytes(StandardCharsets.UTF_8);
        if (keyBytes.length < 32) {
            throw new IllegalStateException(
                    "JWT_SECRET debe tener al menos 32 bytes. Configúralo en backend/.env.");
        }
        return Keys.hmacShaKeyFor(keyBytes);
    }
}
