package es.hair.backend.citas;

import org.junit.jupiter.api.Test;
import org.opentest4j.TestAbortedException;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TestDatabaseSafetyTest {

    @Test
    void permiteSoloLaBaseExactaDePruebas() {
        assertDoesNotThrow(() -> TestDatabaseSafety.assumeOnlyTestDatabase(
                "jdbc:mysql://127.0.0.1:3306/hAIr_test?sslMode=DISABLED"));
    }

    @Test
    void rechazaLaBaseProductivaYLosNombresParecidos() {
        assertThrows(TestAbortedException.class, () -> TestDatabaseSafety.assumeOnlyTestDatabase(
                "jdbc:mysql://127.0.0.1:3306/hAIr"));
        assertThrows(TestAbortedException.class, () -> TestDatabaseSafety.assumeOnlyTestDatabase(
                "jdbc:mysql://127.0.0.1:3306/hAIr_test_extra"));
    }
}
