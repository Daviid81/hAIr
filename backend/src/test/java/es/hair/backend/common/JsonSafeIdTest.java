package es.hair.backend.common;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class JsonSafeIdTest {

    @Test
    void aceptaElMayorIdRepresentableExactamenteEnJson() {
        assertEquals(JsonSafeId.MAX_SAFE_INTEGER,
                JsonSafeId.require(JsonSafeId.MAX_SAFE_INTEGER));
    }

    @Test
    void rechazaIdsQueNoSonPositivosOExcedenLaPrecisionDeJson() {
        assertThrows(IllegalStateException.class, () -> JsonSafeId.require(0));
        assertThrows(IllegalStateException.class, () -> JsonSafeId.require(-1));
        assertThrows(IllegalStateException.class,
                () -> JsonSafeId.require(JsonSafeId.MAX_SAFE_INTEGER + 1));
    }
}
