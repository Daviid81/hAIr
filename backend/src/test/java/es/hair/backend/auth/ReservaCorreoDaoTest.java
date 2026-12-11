package es.hair.backend.auth;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.jdbc.core.JdbcTemplate;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class ReservaCorreoDaoTest {

    @Mock
    private JdbcTemplate jdbcTemplate;

    @Test
    void exigeUsuarioLocalYClaveIdempotenciaAntesDeAccederALaBase() {
        ReservaCorreoDao dao = new ReservaCorreoDao(jdbcTemplate);
        LocalDateTime expiry = LocalDateTime.of(2026, 12, 31, 23, 59);

        assertThrows(NullPointerException.class, () -> dao.reservar(
                "usuario@example.com", "firebase-uid", null, "key-1", expiry));
        assertThrows(NullPointerException.class, () -> dao.reservar(
                "usuario@example.com", "firebase-uid", 1L, null, expiry));

        verifyNoInteractions(jdbcTemplate);
    }
}
