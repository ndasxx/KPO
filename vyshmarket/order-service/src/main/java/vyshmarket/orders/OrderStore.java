package vyshmarket.orders;

import vyshmarket.common.Db;
import vyshmarket.common.Jet;
import vyshmarket.common.Money;
import vyshmarket.common.SimpleJson;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class OrderStore {

    private final Connection db;

    public Connection connection() {
        return db;
    }

    public OrderStore(Connection db) throws SQLException {
        this.db = db;
        Db.execute(db, """
                CREATE TABLE IF NOT EXISTS orders(
                    id TEXT PRIMARY KEY,
                    user_id TEXT NOT NULL,
                    amount_cents INTEGER NOT NULL,
                    description TEXT NOT NULL,
                    status TEXT NOT NULL,
                    fail_reason TEXT,
                    created_at TEXT NOT NULL)
                """);
        Db.execute(db, """
                CREATE TABLE IF NOT EXISTS outbox(
                    id TEXT PRIMARY KEY,
                    topic TEXT NOT NULL,
                    payload TEXT NOT NULL,
                    published INTEGER NOT NULL DEFAULT 0)
                """);
        Db.execute(db, """
                CREATE TABLE IF NOT EXISTS inbox(
                    event_id TEXT PRIMARY KEY,
                    processed_at TEXT NOT NULL)
                """);
    }

    public Map<String, Object> createOrder(String userId, long amountCents, String description) throws SQLException {
        String orderId = UUID.randomUUID().toString();
        String eventId = UUID.randomUUID().toString();
        String createdAt = Instant.now().toString();

        Map<String, Object> event = new LinkedHashMap<>();
        event.put("event_id", eventId);
        event.put("order_id", orderId);
        event.put("user_id", userId);
        event.put("amount_cents", amountCents);

        return Db.tx(db, c -> {
            try (PreparedStatement insert = c.prepareStatement(
                    "INSERT INTO orders(id, user_id, amount_cents, description, status, created_at)"
                            + " VALUES(?, ?, ?, ?, 'NEW', ?)")) {
                insert.setString(1, orderId);
                insert.setString(2, userId);
                insert.setLong(3, amountCents);
                insert.setString(4, description);
                insert.setString(5, createdAt);
                insert.executeUpdate();
            }
            try (PreparedStatement outbox = c.prepareStatement(
                    "INSERT INTO outbox(id, topic, payload) VALUES(?, ?, ?)")) {
                outbox.setString(1, eventId);
                outbox.setString(2, Jet.ORDER_PAYMENT);
                outbox.setString(3, SimpleJson.write(event));
                outbox.executeUpdate();
            }
            return findById(c, orderId);
        });
    }

    public boolean applyPaymentResult(String eventId, String orderId, String status, String reason) throws SQLException {
        String orderStatus = switch (status) {
            case "SUCCESS", "PAID" -> "FINISHED";
            case "FAILED" -> "CANCELLED";
            default -> throw new IllegalArgumentException("Неизвестный результат оплаты: " + status);
        };
        return Db.tx(db, c -> {
            try (PreparedStatement inbox = c.prepareStatement(
                    "INSERT OR IGNORE INTO inbox(event_id, processed_at) VALUES(?, ?)")) {
                inbox.setString(1, eventId);
                inbox.setString(2, Instant.now().toString());
                if (inbox.executeUpdate() == 0) {
                    return false;
                }
            }
            try (PreparedStatement update = c.prepareStatement(
                    "UPDATE orders SET status = ?, fail_reason = ? WHERE id = ? AND status = 'NEW'")) {
                update.setString(1, orderStatus);
                update.setString(2, reason);
                update.setString(3, orderId);
                update.executeUpdate();
            }
            return true;
        });
    }

    public Map<String, Object> find(String orderId) throws SQLException {
        synchronized (db) {
            return findById(db, orderId);
        }
    }

    public List<Map<String, Object>> listByUser(String userId) throws SQLException {
        synchronized (db) {
            List<Map<String, Object>> result = new ArrayList<>();
            try (PreparedStatement select = db.prepareStatement(
                    "SELECT * FROM orders WHERE user_id = ? ORDER BY created_at, rowid")) {
                select.setString(1, userId);
                ResultSet rs = select.executeQuery();
                while (rs.next()) {
                    result.add(toMap(rs));
                }
            }
            return result;
        }
    }

    private static Map<String, Object> findById(Connection c, String orderId) throws SQLException {
        try (PreparedStatement select = c.prepareStatement("SELECT * FROM orders WHERE id = ?")) {
            select.setString(1, orderId);
            ResultSet rs = select.executeQuery();
            return rs.next() ? toMap(rs) : null;
        }
    }

    private static Map<String, Object> toMap(ResultSet rs) throws SQLException {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("orderId", rs.getString("id"));
        map.put("userId", rs.getString("user_id"));
        map.put("amount", Money.toRubles(rs.getLong("amount_cents")));
        map.put("description", rs.getString("description"));
        String status = rs.getString("status");
        map.put("status", switch (status) {
            case "PAID" -> "FINISHED";
            case "FAILED" -> "CANCELLED";
            default -> status;
        });
        map.put("failReason", rs.getString("fail_reason"));
        map.put("createdAt", rs.getString("created_at"));
        return map;
    }
}
