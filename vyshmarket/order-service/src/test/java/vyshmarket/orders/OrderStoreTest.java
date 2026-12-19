package vyshmarket.orders;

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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OrderStoreTest {

    @TempDir
    Path tempDir;

    private Connection connection;
    private OrderStore store;

    @BeforeEach
    void setUp() throws Exception {
        connection = Db.connect(tempDir.resolve("orders.db"));
        store = new OrderStore(connection);
    }

    @AfterEach
    void tearDown() throws SQLException {
        if (connection != null) {
            connection.close();
        }
    }

    @Test
    void createOrder_persistsOrderAndOutboxEvent() throws Exception {
        var order = store.createOrder("u1", 10050, "Мерч ВШЭ");

        assertEquals("NEW", order.get("status"));
        assertEquals(new BigDecimal("100.50"), order.get("amount"));
        assertNotNull(order.get("orderId"));

        try (PreparedStatement ps = store.connection().prepareStatement(
                "SELECT COUNT(*) FROM outbox WHERE published = 0")) {
            ResultSet rs = ps.executeQuery();
            rs.next();
            assertEquals(1, rs.getInt(1));
        }
    }

    @Test
    void paymentResult_updatesStatusAndDeduplicates() throws Exception {
        String orderId = (String) store.createOrder("u1", 1000, "Тест").get("orderId");

        assertTrue(store.applyPaymentResult("evt-1", orderId, "SUCCESS", null));
        assertEquals("FINISHED", store.find(orderId).get("status"));

        assertFalse(store.applyPaymentResult("evt-1", orderId, "SUCCESS", null));

        assertTrue(store.applyPaymentResult("evt-2", orderId, "FAILED", "Странный дубль"));
        assertEquals("FINISHED", store.find(orderId).get("status"));
        assertNull(store.find(orderId).get("failReason"));
    }

    @Test
    void failedPayment_storesReason() throws Exception {
        String orderId = (String) store.createOrder("u1", 1000, "Тест").get("orderId");
        store.applyPaymentResult("evt-1", orderId, "FAILED", "Недостаточно средств на счёте");

        assertEquals("CANCELLED", store.find(orderId).get("status"));
        assertEquals("Недостаточно средств на счёте", store.find(orderId).get("failReason"));
    }

    @Test
    void listByUser_filtersAndFindReturnsNullForUnknown() throws Exception {
        store.createOrder("u1", 100, "A");
        store.createOrder("u1", 200, "B");
        store.createOrder("u2", 300, "C");

        assertEquals(2, store.listByUser("u1").size());
        assertEquals(1, store.listByUser("u2").size());
        assertNull(store.find("несуществующий-id"));
    }
}
