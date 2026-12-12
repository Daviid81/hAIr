package es.hair.backend.citas;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CitasServiceConcurrencySafetyTest {

    @Test
    void soloAceptaElNombreExactoDeLaBaseDePruebas() {
        assertTrue(CitasServiceConcurrencyIntegrationTest.esBaseExclusivaDePruebas("hAIr_test"));
        assertFalse(CitasServiceConcurrencyIntegrationTest.esBaseExclusivaDePruebas("hair_test"));
        assertFalse(CitasServiceConcurrencyIntegrationTest.esBaseExclusivaDePruebas("HAIR_TEST"));
        assertFalse(CitasServiceConcurrencyIntegrationTest.esBaseExclusivaDePruebas("hAIr"));
    }
}
