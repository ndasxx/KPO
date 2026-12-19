package vyshmarket.payments;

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
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.Map;

public class PaymentsApp {

    private final PaymentStore store;

    public PaymentsApp(PaymentStore store) {
        this.store = store;
    }

    public static void main(String[] args) throws Exception {
        int port = Integer.parseInt(System.getenv().getOrDefault("PORT", "8082"));
        String natsUrl = System.getenv().getOrDefault("NATS_URL", "nats://localhost:4222");
        Path dbFile = Path.of(System.getenv().getOrDefault("DB_PATH", "data/payments.db"));
        Files.createDirectories(dbFile.toAbsolutePath().getParent());

        PaymentStore store = new PaymentStore(Db.connect(dbFile));
        Connection nats = Jet.connect(natsUrl);
        Jet.ensureStream(nats);

        Jet.startConsumer(nats, Jet.ORDER_PAYMENT, "payments-order-payment", message -> {
            Map<?, ?> event = SimpleJson.parseObject(new String(message.getData(), StandardCharsets.UTF_8));
            BigDecimal amount = (BigDecimal) event.get("amount_cents");
            store.processOrderPayment(
                    Http.requiredString(event, "event_id"),
                    Http.requiredString(event, "order_id"),
                    Http.requiredString(event, "user_id"),
                    amount.longValueExact());
        });
        new OutboxPublisher(store.connection(), nats.jetStream()).start();

        HttpServer server = HttpServer.create(new InetSocketAddress(port), 0);
        PaymentsApp app = new PaymentsApp(store);
        server.createContext("/", app::handle);
        server.start();
        System.out.println("Payments Service слушает порт " + port);
    }

    private void handle(HttpExchange exchange) throws IOException {
        String method = exchange.getRequestMethod();
        String path = exchange.getRequestURI().getPath();
        try {
            if (method.equals("GET") && path.equals("/health")) {
                Http.json(exchange, 200, SimpleJson.write(Map.of("status", "ok", "service", "payments")));
            } else if (method.equals("POST") && path.equals("/accounts")) {
                createAccount(exchange);
            } else if (method.equals("POST") && path.equals("/accounts/topup")) {
                topUp(exchange);
            } else if (method.equals("GET") && path.equals("/accounts/balance")) {
                balance(exchange);
            } else if (method.equals("GET") && path.startsWith("/payments/")) {
                getPayment(exchange);
            } else {
                Http.error(exchange, 404, "Неизвестный endpoint: " + method + " " + path);
            }
        } catch (IllegalArgumentException e) {
            Http.error(exchange, 400, e.getMessage());
        } catch (Exception e) {
            Http.error(exchange, 500, "Внутренняя ошибка payments: " + e.getMessage());
        }
    }

    private void createAccount(HttpExchange exchange) throws IOException, SQLException {
        Map<?, ?> request = Http.readJson(exchange);
        String userId = Http.requiredString(request, "user_id");
        Http.json(exchange, 201, SimpleJson.write(store.createAccount(userId)));
    }

    private void topUp(HttpExchange exchange) throws IOException, SQLException {
        Map<?, ?> request = Http.readJson(exchange);
        String userId = Http.requiredString(request, "user_id");
        long amountCents = Money.toCents(request.get("amount"));
        Map<String, Object> account = store.topUp(userId, amountCents);
        if (account == null) {
            Http.error(exchange, 404, "Счёт пользователя " + userId + " не найден. Сначала POST /accounts");
            return;
        }
        Http.json(exchange, 200, SimpleJson.write(account));
    }

    private void balance(HttpExchange exchange) throws IOException, SQLException {
        String userId = Http.queryUserId(exchange);
        Map<String, Object> account = store.balance(userId);
        if (account == null) {
            Http.error(exchange, 404, "Счёт пользователя " + userId + " не найден");
            return;
        }
        Http.json(exchange, 200, SimpleJson.write(account));
    }

    private void getPayment(HttpExchange exchange) throws IOException, SQLException {
        String orderId = Http.pathParam(exchange, "/payments/");
        String userId = Http.queryUserId(exchange);
        Map<String, Object> payment = store.paymentByOrder(orderId);
        if (payment == null || !userId.equals(payment.get("userId"))) {
            Http.error(exchange, 404, "Платёж по заказу " + orderId + " не найден");
            return;
        }
        Http.json(exchange, 200, SimpleJson.write(payment));
    }
}
