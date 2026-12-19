package vyshmarket.gateway;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import vyshmarket.common.Http;
import vyshmarket.common.SimpleJson;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.LinkedHashMap;
import java.util.Map;

public class GatewayApp {

    private final ServiceClient orders;
    private final ServiceClient payments;

    public GatewayApp(ServiceClient orders, ServiceClient payments) {
        this.orders = orders;
        this.payments = payments;
    }

    public static void main(String[] args) throws IOException {
        int port = Integer.parseInt(System.getenv().getOrDefault("PORT", "8080"));
        String ordersUrl = System.getenv().getOrDefault("ORDERS_URL", "http://localhost:8081");
        String paymentsUrl = System.getenv().getOrDefault("PAYMENTS_URL", "http://localhost:8082");
        GatewayApp app = new GatewayApp(
                new ServiceClient("Orders Service", ordersUrl),
                new ServiceClient("Payments Service", paymentsUrl));

        HttpServer server = HttpServer.create(new InetSocketAddress(port), 0);
        server.createContext("/", app::handle);
        server.start();
        System.out.println("API Gateway слушает порт " + port
                + ", orders=" + ordersUrl + ", payments=" + paymentsUrl);
    }

    private void handle(HttpExchange exchange) throws IOException {
        String method = exchange.getRequestMethod();
        String path = exchange.getRequestURI().getRawPath();
        if (!method.equals("GET") && !method.equals("POST")) {
            exchange.getResponseHeaders().set("Allow", "GET, POST");
            Http.error(exchange, 405, "Метод не поддерживается");
            return;
        }
        try {
            if (method.equals("GET") && path.equals("/health")) {
                health(exchange);
            } else if (matches(path, "/api/orders")) {
                proxy(exchange, orders, path.substring("/api".length()));
            } else if (matches(path, "/api/accounts") || matches(path, "/api/payments")) {
                proxy(exchange, payments, path.substring("/api".length()));
            } else {
                Http.error(exchange, 404, "Неизвестный endpoint: " + path);
            }
        } catch (ServiceClient.ServiceUnavailableException e) {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("error", e.serviceName() + " сейчас недоступен. Попробуйте позже.");
            payload.put("service", e.serviceName());
            Http.json(exchange, 503, SimpleJson.write(payload));
        } catch (Exception e) {
            Http.error(exchange, 500, "Внутренняя ошибка gateway: " + e.getMessage());
        }
    }

    private static boolean matches(String path, String route) {
        return path.equals(route) || path.startsWith(route + "/");
    }

    private static void proxy(HttpExchange exchange, ServiceClient client, String path) throws IOException {
        String rawQuery = exchange.getRequestURI().getRawQuery();
        String fullPath = path + (rawQuery == null ? "" : "?" + rawQuery);
        ServiceClient.Response response;
        if (exchange.getRequestMethod().equals("POST")) {
            String contentType = exchange.getRequestHeaders().getFirst("Content-Type");
            response = client.post(fullPath, contentType == null ? "application/json" : contentType,
                    Http.readBody(exchange));
        } else {
            response = client.get(fullPath);
        }
        Http.bytes(exchange, response.status(), response.contentType(), response.body());
    }

    private void health(HttpExchange exchange) throws IOException {
        Map<String, Object> status = new LinkedHashMap<>();
        status.put("gateway", "ok");
        status.put("orders", ping(orders));
        status.put("payments", ping(payments));
        Http.json(exchange, 200, SimpleJson.write(status));
    }

    private static String ping(ServiceClient client) {
        try {
            return client.get("/health").status() == 200 ? "ok" : "down";
        } catch (ServiceClient.ServiceUnavailableException e) {
            return "down";
        }
    }
}
