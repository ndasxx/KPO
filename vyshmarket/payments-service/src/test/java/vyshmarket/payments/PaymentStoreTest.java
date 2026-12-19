package vyshmarket.payments;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import vyshmarket.common.Db;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PaymentStoreTest {

    @TempDir
    Path tempDir;

    private Connection connection;
    private PaymentStore store;

    @BeforeEach
    void setUp() throws Exception {
        connection = Db.connect(tempDir.resolve("payments.db"));
        store = new PaymentStore(connection);
        store.createAccount("u1");
        store.topUp("u1", 100_00);
    }

    @AfterEach
    void tearDown() throws SQLException {
        if (connection != null) {
            connection.close();
        }
    }

    private long balanceCents(String userId) throws Exception {
        return ((BigDecimal) store.balance(userId).get("balance")).movePointRight(2).longValueExact();
    }

    @Test
    void createAccount_isIdempotentAndTopUpAdds() throws Exception {
        assertEquals(new BigDecimal("0.00"), store.createAccount("u2").get("balance"));
        store.topUp("u2", 50_00);
        store.topUp("u2", 25_50);
        assertEquals(75_50, balanceCents("u2"));
        assertNull(store.topUp("unknown", 100));
        assertNull(store.balance("unknown"));
    }

    @Test
    void rejectsTopUpThatWouldOverflowBalance() throws Exception {
        store.createAccount("u2");
        store.topUp("u2", Long.MAX_VALUE);
        assertThrows(IllegalArgumentException.class, () -> store.topUp("u2", 1));
        assertEquals(Long.MAX_VALUE, balanceCents("u2"));
    }

    @Test
    void successfulPayment_chargesOnceAndWritesOutbox() throws Exception {
        String result = store.processOrderPayment("evt-1", "order-1", "u1", 40_00);

        assertEquals("SUCCESS", result);
        assertEquals(60_00, balanceCents("u1"));
        assertEquals("SUCCESS", store.paymentByOrder("order-1").get("status"));

        try (PreparedStatement ps = store.connection().prepareStatement(
                "SELECT COUNT(*) FROM outbox WHERE published = 0")) {
            ResultSet rs = ps.executeQuery();
            rs.next();
            assertEquals(1, rs.getInt(1));
        }
    }

    @Test
    void duplicateEvent_doesNotChargeTwice() throws Exception {
        store.processOrderPayment("evt-1", "order-1", "u1", 40_00);
        String duplicate = store.processOrderPayment("evt-1", "order-1", "u1", 40_00);

        assertEquals("DUPLICATE", duplicate);
        assertEquals(60_00, balanceCents("u1"));
    }

    @Test
    void sameOrderWithDifferentEventId_doesNotChargeTwice() throws Exception {
        store.processOrderPayment("evt-1", "order-1", "u1", 40_00);
        String second = store.processOrderPayment("evt-2", "order-1", "u1", 40_00);

        assertEquals("ALREADY_PAID", second);
        assertEquals(60_00, balanceCents("u1"));
    }

    @Test
    void insufficientFunds_failsWithoutCharge() throws Exception {
        String result = store.processOrderPayment("evt-1", "order-1", "u1", 150_00);

        assertEquals("FAILED", result);
        assertEquals(100_00, balanceCents("u1"));
        assertEquals("Недостаточно средств на счёте", store.paymentByOrder("order-1").get("reason"));
    }

    @Test
    void unknownAccount_fails() throws Exception {
        String result = store.processOrderPayment("evt-1", "order-1", "ghost", 10_00);
        assertEquals("FAILED", result);
        assertEquals("Счёт пользователя не найден", store.paymentByOrder("order-1").get("reason"));
    }

    @Test
    void parallelTopUps_doNotLoseMoney() throws Exception {
        int threads = 4;
        int perThread = 25;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch done = new CountDownLatch(threads);
        for (int t = 0; t < threads; t++) {
            pool.submit(() -> {

                try (var connection = Db.connect(tempDir.resolve("payments.db"))) {
                    PaymentStore parallelStore = new PaymentStore(connection);
                    for (int i = 0; i < perThread; i++) {
                        parallelStore.topUp("u1", 100);
                    }
                } catch (Exception e) {
                    throw new RuntimeException(e);
                } finally {
                    done.countDown();
                }
            });
        }
        assertTrue(done.await(60, TimeUnit.SECONDS));
        pool.shutdown();
        assertEquals(100_00 + threads * perThread * 100, balanceCents("u1"));
    }

    @Test
    void parallelPayments_neverGoNegativeAndChargeConsistently() throws Exception {
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch done = new CountDownLatch(threads);
        List<String> results = java.util.Collections.synchronizedList(new ArrayList<>());
        for (int t = 0; t < threads; t++) {
            int orderNumber = t;
            pool.submit(() -> {
                try (var connection = Db.connect(tempDir.resolve("payments.db"))) {
                    PaymentStore parallelStore = new PaymentStore(connection);
                    results.add(parallelStore.processOrderPayment(
                            "evt-" + orderNumber, "order-" + orderNumber, "u1", 30_00));
                } catch (Exception e) {
                    throw new RuntimeException(e);
                } finally {
                    done.countDown();
                }
            });
        }
        assertTrue(done.await(60, TimeUnit.SECONDS));
        pool.shutdown();

        long successCount = results.stream().filter("SUCCESS"::equals).count();
        assertEquals(3, successCount);
        assertEquals(10_00, balanceCents("u1"));
    }
}
