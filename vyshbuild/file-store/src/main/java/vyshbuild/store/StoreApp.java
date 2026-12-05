package vyshbuild.store;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import vyshbuild.common.Http;
import vyshbuild.common.Multipart;
import vyshbuild.common.SimpleJson;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

public class StoreApp {

    public static void main(String[] args) throws IOException {
        int port = Integer.parseInt(System.getenv().getOrDefault("PORT", "8081"));
        Path dataDir = Path.of(System.getenv().getOrDefault("DATA_DIR", "data"));
        ArtifactStore store = new ArtifactStore(dataDir);

        HttpServer server = HttpServer.create(new InetSocketAddress(port), 0);
        server.createContext("/", exchange -> handle(exchange, store));
        server.start();
        System.out.println("File Storing Service слушает порт " + port + ", файлы в " + dataDir.toAbsolutePath());
    }

    private static void handle(HttpExchange exchange, ArtifactStore store) throws IOException {
        String method = exchange.getRequestMethod();
        String path = exchange.getRequestURI().getPath();
        try {
            if (method.equals("GET") && path.equals("/health")) {
                Http.json(exchange, 200, SimpleJson.write(Map.of("status", "ok", "service", "file-store")));
            } else if (method.equals("POST") && path.equals("/internal/artifacts")) {
                upload(exchange, store);
            } else if (method.equals("GET") && path.startsWith("/internal/artifacts/")) {
                download(exchange, store);
            } else if (method.equals("GET") && path.equals("/internal/submissions")) {
                list(exchange, store);
            } else if (method.equals("GET") && path.startsWith("/internal/submissions/")) {
                getSubmission(exchange, store);
            } else {
                Http.error(exchange, 404, "Неизвестный endpoint: " + method + " " + path);
            }
        } catch (IllegalArgumentException e) {
            Http.error(exchange, 400, e.getMessage());
        } catch (Exception e) {
            Http.error(exchange, 500, "Внутренняя ошибка file-store: " + e.getMessage());
        }
    }

    private static void upload(HttpExchange exchange, ArtifactStore store) throws IOException {
        byte[] body = Http.readBody(exchange);
        List<Multipart.Part> parts = Multipart.parse(body, exchange.getRequestHeaders().getFirst("Content-Type"));
        Multipart.Part student = Multipart.find(parts, "student");
        Multipart.Part assignment = Multipart.find(parts, "assignmentId");
        Multipart.Part file = Multipart.find(parts, "file");

        if (student == null || student.text().isBlank()) {
            throw new IllegalArgumentException("Поле 'student' обязательно");
        }
        if (assignment == null || assignment.text().isBlank()) {
            throw new IllegalArgumentException("Поле 'assignmentId' обязательно");
        }
        if (file == null || file.filename() == null) {
            throw new IllegalArgumentException("Поле 'file' с файлом обязательно");
        }

        Submission saved = store.save(student.text().trim(), assignment.text().trim(),
                file.filename(), file.content());
        Http.json(exchange, 201, saved.toJson());
    }

    private static void download(HttpExchange exchange, ArtifactStore store) throws IOException {
        String artifactId = Http.pathParam(exchange, "/internal/artifacts/");
        byte[] content = store.readArtifact(artifactId);
        Submission submission = store.findByArtifact(artifactId);
        if (content == null || submission == null) {
            Http.error(exchange, 404, "Артефакт " + artifactId + " не найден");
            return;
        }
        String encodedName = URLEncoder.encode(submission.fileName(), StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Disposition",
                "attachment; filename*=UTF-8''" + encodedName);
        Http.bytes(exchange, 200, "application/octet-stream", content);
    }

    private static void list(HttpExchange exchange, ArtifactStore store) throws IOException {
        String assignmentId = Http.query(exchange).get("assignmentId");
        List<Map<String, Object>> result = store.list(assignmentId).stream()
                .map(Submission::toMap)
                .toList();
        Http.json(exchange, 200, SimpleJson.write(result));
    }

    private static void getSubmission(HttpExchange exchange, ArtifactStore store) throws IOException {
        String submissionId = Http.pathParam(exchange, "/internal/submissions/");
        Submission submission = store.findSubmission(submissionId);
        if (submission == null) {
            Http.error(exchange, 404, "Сдача " + submissionId + " не найдена");
            return;
        }
        Http.json(exchange, 200, submission.toJson());
    }
}
