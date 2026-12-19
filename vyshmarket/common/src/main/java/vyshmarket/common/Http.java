package vyshmarket.common;

import com.sun.net.httpserver.HttpExchange;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

public final class Http {

    public static final int MAX_BODY = 64 * 1024 * 1024;

    private Http() {
    }

    public static void json(HttpExchange exchange, int status, String body) throws IOException {
        send(exchange, status, "application/json; charset=utf-8", body.getBytes(StandardCharsets.UTF_8));
    }

    public static void bytes(HttpExchange exchange, int status, String contentType, byte[] body) throws IOException {
        send(exchange, status, contentType, body);
    }

    private static void send(HttpExchange exchange, int status, String contentType, byte[] body) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.sendResponseHeaders(status, body.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
        }
    }

    public static void error(HttpExchange exchange, int status, String message) throws IOException {
        Map<String, Object> payload = new HashMap<>();
        payload.put("error", message);
        json(exchange, status, SimpleJson.write(payload));
    }

    public static byte[] readBody(HttpExchange exchange) throws IOException {
        try (InputStream in = exchange.getRequestBody()) {
            byte[] body = in.readNBytes(MAX_BODY + 1);
            if (body.length > MAX_BODY) {
                throw new IOException("Тело запроса больше 64 МБ");
            }
            return body;
        }
    }

    public static Map<?, ?> readJson(HttpExchange exchange) throws IOException {
        return SimpleJson.parseObject(new String(readBody(exchange), StandardCharsets.UTF_8));
    }

    public static String requiredString(Map<?, ?> object, String field) {
        if (object.get(field) instanceof String value && !value.isBlank()) {
            return value;
        }
        throw new IllegalArgumentException("Поле '" + field + "' обязательно");
    }

    public static String queryUserId(HttpExchange exchange) {
        String userId = query(exchange).get("user_id");
        if (userId == null || userId.isBlank()) {
            throw new IllegalArgumentException("Нужен query-параметр user_id");
        }
        return userId;
    }

    private static Map<String, String> query(HttpExchange exchange) {
        Map<String, String> params = new HashMap<>();
        String raw = exchange.getRequestURI().getRawQuery();
        if (raw == null || raw.isEmpty()) {
            return params;
        }
        for (String pair : raw.split("&")) {
            String[] kv = pair.split("=", 2);
            String key = URLDecoder.decode(kv[0], StandardCharsets.UTF_8);
            String value = kv.length > 1 ? URLDecoder.decode(kv[1], StandardCharsets.UTF_8) : "";
            params.put(key, value);
        }
        return params;
    }

    public static String pathParam(HttpExchange exchange, String prefix) {
        String path = exchange.getRequestURI().getPath();
        return path.substring(prefix.length());
    }
}
