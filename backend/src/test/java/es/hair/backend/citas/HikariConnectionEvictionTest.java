package es.hair.backend.citas;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class HikariConnectionEvictionTest {

    @Test
    void evictedConnectionIsClosedAndNotBorrowedAgain() throws Exception {
        DataSource physicalDataSource = mock(DataSource.class);
        List<Connection> physicalConnections = new CopyOnWriteArrayList<>();
        CountDownLatch physicalConnectionClosed = new CountDownLatch(1);
        when(physicalDataSource.getConnection()).thenAnswer(invocation -> {
            Connection physicalConnection = newPhysicalConnection(physicalConnectionClosed);
            physicalConnections.add(physicalConnection);
            return physicalConnection;
        });

        HikariConfig config = new HikariConfig();
        config.setDataSource(physicalDataSource);
        config.setMinimumIdle(0);
        config.setMaximumPoolSize(1);
        config.setConnectionTimeout(5_000);
        config.setInitializationFailTimeout(-1);

        try (HikariDataSource pool = new HikariDataSource(config)) {
            try (Connection contaminated = pool.getConnection()) {
                pool.evictConnection(contaminated);
            }

            try (Connection replacement = pool.getConnection()) {
                assertTrue(replacement.isValid(1));
                assertTrue(physicalConnectionClosed.await(2, TimeUnit.SECONDS));
                assertTrue(physicalConnections.getFirst().isClosed());
                assertNotSame(physicalConnections.getFirst(), physicalConnections.getLast());
            }
        }
    }

    private Connection newPhysicalConnection(CountDownLatch physicalConnectionClosed) {
        AtomicBoolean closed = new AtomicBoolean();
        return (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "getAutoCommit" -> true;
                    case "isReadOnly" -> false;
                    case "getTransactionIsolation" -> Connection.TRANSACTION_READ_COMMITTED;
                    case "getNetworkTimeout" -> 0;
                    case "isClosed" -> closed.get();
                    case "isValid" -> !closed.get();
                    case "close", "abort" -> {
                        closed.set(true);
                        physicalConnectionClosed.countDown();
                        yield null;
                    }
                    case "clearWarnings", "setAutoCommit", "setReadOnly", "setTransactionIsolation",
                         "setCatalog", "setSchema", "setNetworkTimeout" -> null;
                    case "getCatalog", "getSchema", "getWarnings" -> null;
                    case "toString" -> "test-physical-connection";
                    default -> throw new SQLException("Unexpected JDBC method: " + method.getName());
                });
    }
}
