package vyshmarket.orders;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.nats.client.Connection;
import vyshmarket.common.Db;
import vyshmarket.common.Http;
import vyshmarket.common.Jet;
import vyshmarket.common.Money;
import vyshmarket.common.OutboxPublisher;
import vyshmarket.common.SimpleJson;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.Map;

public class OrdersApp {

    private final OrderStore store;

    public OrdersApp(OrderStore store) {
        this.store = store;
    }

    public static void main(String[] args) throws Exception {
        int port = Integer.parseInt(System.getenv().getOrDefault("PORT", "8081"));
        String natsUrl = System.getenv().getOrDefault("NATS_URL", "nats://localhost:4222");
        Path dbFile = Path.of(System.getenv().getOrDefault("DB_PATH", "data/orders.db"));
        Files.createDirectories(dbFile.toAbsolutePath().getParent());

        OrderStore store = new OrderStore(Db.connect(dbFile));
        Connection nats = Jet.connect(natsUrl);
        Jet.ensureStream(nats);

        Jet.startConsumer(nats, Jet.PAYMENT_RESULT, "orders-payment-result", message -> {
            Map<?, ?> event = SimpleJson.parseObject(new String(message.getData(), StandardCharsets.UTF_8));
            store.applyPaymentResult(
                    Http.requiredString(event, "event_id"),
                    Http.requiredString(event, "order_id"),
                    Http.requiredString(event, "status"),
                    (String) event.get("reason"));
        });
        new OutboxPublisher(store.connection(), nats.jetStream()).start();

        HttpServer server = HttpServer.create(new InetSocketAddress(port), 0);
        OrdersApp app = new OrdersApp(store);
        server.createContext("/", app::handle);
        server.start();
        System.out.println("Orders Service слушает порт " + port);
    }

    private void handle(HttpExchange exchange) throws IOException {
        String method = exchange.getRequestMethod();
        String path = exchange.getRequestURI().getPath();
        try {
            if (method.equals("GET") && path.equals("/health")) {
                Http.json(exchange, 200, SimpleJson.write(Map.of("status", "ok", "service", "orders")));
            } else if (method.equals("POST") && path.equals("/orders")) {
                createOrder(exchange);
            } else if (method.equals("GET") && path.equals("/orders")) {
                listOrders(exchange);
            } else if (method.equals("GET") && path.startsWith("/orders/")) {
                getOrder(exchange);
            } else {
                Http.error(exchange, 404, "Неизвестный endpoint: " + method + " " + path);
            }
        } catch (IllegalArgumentException e) {
            Http.error(exchange, 400, e.getMessage());
        } catch (Exception e) {
            Http.error(exchange, 500, "Внутренняя ошибка orders: " + e.getMessage());
        }
    }

    private void createOrder(HttpExchange exchange) throws IOException, SQLException {
        Map<?, ?> request = Http.readJson(exchange);
        String userId = Http.requiredString(request, "user_id");
        long amountCents = Money.toCents(request.get("amount"));
        String description = request.get("description") instanceof String s && !s.isBlank() ? s : "Заказ ВышМаркет";

        Map<String, Object> order = store.createOrder(userId, amountCents, description);
        Http.json(exchange, 201, SimpleJson.write(order));
    }

    private void listOrders(HttpExchange exchange) throws IOException, SQLException {
        String userId = Http.queryUserId(exchange);
        Http.json(exchange, 200, SimpleJson.write(store.listByUser(userId)));
    }

    private void getOrder(HttpExchange exchange) throws IOException, SQLException {
        String orderId = Http.pathParam(exchange, "/orders/");
        String userId = Http.queryUserId(exchange);
        Map<String, Object> order = store.find(orderId);
        if (order == null || !userId.equals(order.get("userId"))) {
            Http.error(exchange, 404, "Заказ " + orderId + " не найден");
            return;
        }
        Http.json(exchange, 200, SimpleJson.write(order));
    }
}
