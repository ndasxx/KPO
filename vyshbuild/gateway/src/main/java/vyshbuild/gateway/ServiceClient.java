package vyshbuild.gateway;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

public class ServiceClient {

    public static class ServiceUnavailableException extends RuntimeException {
        private final String serviceName;

        public ServiceUnavailableException(String serviceName, Throwable cause) {
            super(serviceName + " недоступен: " + cause, cause);
            this.serviceName = serviceName;
        }

        public String serviceName() {
            return serviceName;
        }
    }

    public record Response(int status, byte[] body, String contentType) {
        public String text() {
            return new String(body, java.nio.charset.StandardCharsets.UTF_8);
        }
    }

    private final String serviceName;
    private final String baseUrl;
    private final HttpClient client;

    public ServiceClient(String serviceName, String baseUrl) {
        this.serviceName = serviceName;
        this.baseUrl = baseUrl;
        this.client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3))
                .build();
    }

    public Response get(String path) {
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .timeout(Duration.ofSeconds(10))
                .GET()
                .build();
        return send(request);
    }

    public Response post(String path, String contentType, byte[] body) {
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", contentType)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                .build();
        return send(request);
    }

    private Response send(HttpRequest request) {
        try {
            HttpResponse<byte[]> response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
            String contentType = response.headers().firstValue("Content-Type").orElse("application/json");
            return new Response(response.statusCode(), response.body(), contentType);
        } catch (IOException e) {
            throw new ServiceUnavailableException(serviceName, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ServiceUnavailableException(serviceName, e);
        }
    }
}
