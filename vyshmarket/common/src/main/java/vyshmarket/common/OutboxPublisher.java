package vyshmarket.common;

import io.nats.client.JetStream;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;

public class OutboxPublisher {

    public record OutboxRow(String id, String topic, String payload) {
    }

    private final Connection db;
    private final JetStream js;
    private volatile boolean running = true;

    public OutboxPublisher(Connection db, JetStream js) {
        this.db = db;
        this.js = js;
    }

    public void start() {
        Thread thread = new Thread(this::loop, "outbox-publisher");
        thread.setDaemon(true);
        thread.start();
    }

    public void stop() {
        running = false;
    }

    private void loop() {
        while (running) {
            try {
                publishPendingOnce();
            } catch (Exception e) {

                System.out.println("Outbox: не удалось опубликовать, повторю: " + e.getMessage());
            }
            try {
                Thread.sleep(500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    public void publishPendingOnce() throws Exception {
        List<OutboxRow> pending;
        synchronized (db) {
            pending = new ArrayList<>();
            try (PreparedStatement select = db.prepareStatement(
                    "SELECT id, topic, payload FROM outbox WHERE published = 0 ORDER BY rowid LIMIT 50")) {
                ResultSet rs = select.executeQuery();
                while (rs.next()) {
                    pending.add(new OutboxRow(rs.getString("id"), rs.getString("topic"), rs.getString("payload")));
                }
            }
        }
        for (OutboxRow row : pending) {
            Jet.publish(js, row.topic(), row.id(), row.payload());
            synchronized (db) {
                try (PreparedStatement update = db.prepareStatement(
                        "UPDATE outbox SET published = 1 WHERE id = ?")) {
                    update.setString(1, row.id());
                    update.executeUpdate();
                }
            }
            System.out.println("Outbox: опубликовано " + row.topic() + " " + row.id());
        }
    }
}
