package es.hair.backend.citas;

import org.junit.jupiter.api.Assumptions;

public final class TestDatabaseSafety {

    private static final String ALLOWED_DATABASE = "hAIr_test";
    private static final String MYSQL_PREFIX = "jdbc:mysql://";

    private TestDatabaseSafety() {
    }

    public static void assumeOnlyTestDatabase(String jdbcUrl) {
        String database = null;
        if (jdbcUrl != null && jdbcUrl.startsWith(MYSQL_PREFIX)) {
            int databaseStart = jdbcUrl.indexOf('/', MYSQL_PREFIX.length());
            if (databaseStart >= 0) {
                int databaseEnd = jdbcUrl.indexOf('?', databaseStart + 1);
                if (databaseEnd < 0) {
                    databaseEnd = jdbcUrl.length();
                }
                database = jdbcUrl.substring(databaseStart + 1, databaseEnd);
            }
        }
        String configuredDatabase = database;
        Assumptions.assumeTrue(ALLOWED_DATABASE.equals(configuredDatabase),
                () -> "Las pruebas de integración solo escriben en la base exacta "
                        + ALLOWED_DATABASE + "; URL configurada: " + jdbcUrl);
    }
}
