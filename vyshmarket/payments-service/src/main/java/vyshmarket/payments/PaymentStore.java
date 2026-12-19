package vyshmarket.payments;

import vyshmarket.common.Db;
import vyshmarket.common.Jet;
import vyshmarket.common.Money;
import vyshmarket.common.SimpleJson;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

public class PaymentStore {

    private final Connection db;

    public PaymentStore(Connection db) throws SQLException {
        this.db = db;
        Db.execute(db, "CREATE TABLE IF NOT EXISTS accounts(user_id TEXT PRIMARY KEY, balance_cents INTEGER NOT NULL)");
        Db.execute(db, """
                CREATE TABLE IF NOT EXISTS payments(
                    id TEXT PRIMARY KEY,
                    order_id TEXT NOT NULL UNIQUE,
                    user_id TEXT NOT NULL,
                    amount_cents INTEGER NOT NULL,
                    status TEXT NOT NULL,
                    reason TEXT,
                    created_at TEXT NOT NULL)
                """);
        Db.execute(db, """
                CREATE TABLE IF NOT EXISTS outbox(
                    id TEXT PRIMARY KEY,
                    topic TEXT NOT NULL,
                    payload TEXT NOT NULL,
                    published INTEGER NOT NULL DEFAULT 0)
                """);
        Db.execute(db, "CREATE TABLE IF NOT EXISTS inbox(event_id TEXT PRIMARY KEY, processed_at TEXT NOT NULL)");
    }

    public Connection connection() {
        return db;
    }

    public Map<String, Object> createAccount(String userId) throws SQLException {
        return Db.tx(db, c -> {
            try (PreparedStatement insert = c.prepareStatement(
                    "INSERT OR IGNORE INTO accounts(user_id, balance_cents) VALUES(?, 0)")) {
                insert.setString(1, userId);
                insert.executeUpdate();
            }
            return account(c, userId);
        });
    }

    public Map<String, Object> topUp(String userId, long amountCents) throws SQLException {
        if (amountCents <= 0) {
            throw new IllegalArgumentException("Сумма должна быть положительной");
        }
        return Db.tx(db, c -> {
            try (PreparedStatement update = c.prepareStatement(
                    "UPDATE accounts SET balance_cents = balance_cents + ? WHERE user_id = ? AND balance_cents <= ?")) {
                update.setLong(1, amountCents);
                update.setString(2, userId);
                update.setLong(3, Long.MAX_VALUE - amountCents);
                if (update.executeUpdate() == 0) {
                    if (account(c, userId) == null) {
                        return null;
                    }
                    throw new IllegalArgumentException("Баланс превысит допустимый предел");
                }
            }
            return account(c, userId);
        });
    }

    public Map<String, Object> balance(String userId) throws SQLException {
        synchronized (db) {
            return account(db, userId);
        }
    }

    public Map<String, Object> paymentByOrder(String orderId) throws SQLException {
        synchronized (db) {
            return paymentByOrder(db, orderId);
        }
    }

    public String processOrderPayment(String eventId, String orderId, String userId, long amountCents) throws SQLException {
        if (amountCents <= 0) {
            throw new IllegalArgumentException("Сумма должна быть положительной");
        }
        return Db.tx(db, c -> {
            try (PreparedStatement inbox = c.prepareStatement(
                    "INSERT OR IGNORE INTO inbox(event_id, processed_at) VALUES(?, ?)")) {
                inbox.setString(1, eventId);
                inbox.setString(2, Instant.now().toString());
                if (inbox.executeUpdate() == 0) {
                    return "DUPLICATE";
                }
            }

            if (paymentByOrder(c, orderId) != null) {
                return "ALREADY_PAID";
            }

            String status;
            String reason = null;
            if (account(c, userId) == null) {
                status = "FAILED";
                reason = "Счёт пользователя не найден";
            } else {

                int updated;
                try (PreparedStatement cas = c.prepareStatement(
                        "UPDATE accounts SET balance_cents = balance_cents - ?"
                                + " WHERE user_id = ? AND balance_cents >= ?")) {
                    cas.setLong(1, amountCents);
                    cas.setString(2, userId);
                    cas.setLong(3, amountCents);
                    updated = cas.executeUpdate();
                }
                if (updated == 1) {
                    status = "SUCCESS";
                } else {
                    status = "FAILED";
                    reason = "Недостаточно средств на счёте";
                }
            }

            String resultEventId = UUID.randomUUID().toString();
            try (PreparedStatement payment = c.prepareStatement(
                    "INSERT INTO payments(id, order_id, user_id, amount_cents, status, reason, created_at)"
                            + " VALUES(?, ?, ?, ?, ?, ?, ?)")) {
                payment.setString(1, UUID.randomUUID().toString());
                payment.setString(2, orderId);
                payment.setString(3, userId);
                payment.setLong(4, amountCents);
                payment.setString(5, status);
                payment.setString(6, reason);
                payment.setString(7, Instant.now().toString());
                payment.executeUpdate();
            }

            Map<String, Object> event = new LinkedHashMap<>();
            event.put("event_id", resultEventId);
            event.put("order_id", orderId);
            event.put("status", status);
            event.put("reason", reason);
            try (PreparedStatement outbox = c.prepareStatement(
                    "INSERT INTO outbox(id, topic, payload) VALUES(?, ?, ?)")) {
                outbox.setString(1, resultEventId);
                outbox.setString(2, Jet.PAYMENT_RESULT);
                outbox.setString(3, SimpleJson.write(event));
                outbox.executeUpdate();
            }
            return status;
        });
    }

    private static Map<String, Object> account(Connection c, String userId) throws SQLException {
        try (PreparedStatement select = c.prepareStatement(
                "SELECT user_id, balance_cents FROM accounts WHERE user_id = ?")) {
            select.setString(1, userId);
            ResultSet rs = select.executeQuery();
            if (!rs.next()) {
                return null;
            }
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("userId", rs.getString("user_id"));
            map.put("balance", Money.toRubles(rs.getLong("balance_cents")));
            return map;
        }
    }

    private static Map<String, Object> paymentByOrder(Connection c, String orderId) throws SQLException {
        try (PreparedStatement select = c.prepareStatement("SELECT * FROM payments WHERE order_id = ?")) {
            select.setString(1, orderId);
            ResultSet rs = select.executeQuery();
            return rs.next() ? paymentToMap(rs) : null;
        }
    }

    private static Map<String, Object> paymentToMap(ResultSet rs) throws SQLException {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("paymentId", rs.getString("id"));
        map.put("orderId", rs.getString("order_id"));
        map.put("userId", rs.getString("user_id"));
        map.put("amount", Money.toRubles(rs.getLong("amount_cents")));
        map.put("status", rs.getString("status"));
        map.put("reason", rs.getString("reason"));
        map.put("createdAt", rs.getString("created_at"));
        return map;
    }
}
