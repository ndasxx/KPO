package vyshbuild.analysis;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import vyshbuild.common.Http;
import vyshbuild.common.SimpleJson;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class AnalysisApp {

    private final Map<String, BuildReport> reports = new LinkedHashMap<>();

    public static void main(String[] args) throws IOException {
        int port = Integer.parseInt(System.getenv().getOrDefault("PORT", "8082"));
        AnalysisApp app = new AnalysisApp();

        HttpServer server = HttpServer.create(new InetSocketAddress(port), 0);
        server.createContext("/", app::handle);
        server.start();
        System.out.println("File Analysis Service слушает порт " + port);
    }

    private void handle(HttpExchange exchange) throws IOException {
        String method = exchange.getRequestMethod();
        String path = exchange.getRequestURI().getPath();
        try {
            if (method.equals("GET") && path.equals("/health")) {
                Http.json(exchange, 200, SimpleJson.write(Map.of("status", "ok", "service", "file-analysis")));
            } else if (method.equals("POST") && path.equals("/internal/analyze")) {
                analyze(exchange);
            } else if (method.equals("GET") && path.equals("/internal/reports")) {
                list(exchange);
            } else if (method.equals("GET") && path.startsWith("/internal/reports/by-submission/")) {
                bySubmission(exchange);
            } else if (method.equals("GET") && path.startsWith("/internal/reports/")) {
                getReport(exchange);
            } else {
                Http.error(exchange, 404, "Неизвестный endpoint: " + method + " " + path);
            }
        } catch (IllegalArgumentException e) {
            Http.error(exchange, 400, e.getMessage());
        } catch (Exception e) {
            Http.error(exchange, 500, "Внутренняя ошибка file-analysis: " + e.getMessage());
        }
    }

    @SuppressWarnings("unchecked")
    private synchronized void analyze(HttpExchange exchange) throws IOException {
        String body = new String(Http.readBody(exchange), StandardCharsets.UTF_8);
        Map<String, Object> request = (Map<String, Object>) SimpleJson.parse(body);

        String submissionId = required(request, "submissionId");
        String studentName = required(request, "studentName");
        String assignmentId = required(request, "assignmentId");
        String fileName = required(request, "fileName");
        if (!(request.get("contentBase64") instanceof String contentBase64)) {
            throw new IllegalArgumentException("Поле 'contentBase64' обязательно");
        }
        int attempt = request.get("attempt") instanceof Double d ? d.intValue() : 1;

        byte[] content;
        try {
            content = Base64.getDecoder().decode(contentBase64);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("contentBase64 не является валидным base64");
        }

        List<Check> checks = BuildAnalyzer.analyze(fileName, content);
        boolean success = BuildAnalyzer.success(checks);
        BuildReport report = new BuildReport(
                UUID.randomUUID().toString(), submissionId, studentName, assignmentId, fileName,
                attempt, success ? "GREEN" : "RED", success,
                BuildAnalyzer.summarize(checks), Instant.now().toString(), checks);
        reports.put(report.reportId(), report);
        Http.json(exchange, 200, report.toJson());
    }

    private void list(HttpExchange exchange) throws IOException {
        String assignmentId = Http.query(exchange).get("assignmentId");
        List<Map<String, Object>> result;
        synchronized (this) {
            result = reports.values().stream()
                    .filter(r -> assignmentId == null || r.assignmentId().equals(assignmentId))
                    .map(BuildReport::toMap)
                    .toList();
        }
        Http.json(exchange, 200, SimpleJson.write(result));
    }

    private void bySubmission(HttpExchange exchange) throws IOException {
        String submissionId = Http.pathParam(exchange, "/internal/reports/by-submission/");
        BuildReport found = null;
        synchronized (this) {
            for (BuildReport report : reports.values()) {
                if (report.submissionId().equals(submissionId)) {
                    found = report;
                }
            }
        }
        if (found == null) {
            Http.error(exchange, 404, "Отчёта по сдаче " + submissionId + " пока нет");
            return;
        }
        Http.json(exchange, 200, found.toJson());
    }

    private void getReport(HttpExchange exchange) throws IOException {
        String reportId = Http.pathParam(exchange, "/internal/reports/");
        BuildReport report;
        synchronized (this) {
            report = reports.get(reportId);
        }
        if (report == null) {
            Http.error(exchange, 404, "Отчёт " + reportId + " не найден");
            return;
        }
        Http.json(exchange, 200, report.toJson());
    }

    private static String required(Map<String, Object> request, String field) {
        Object value = request.get(field);
        if (!(value instanceof String s) || s.isBlank()) {
            throw new IllegalArgumentException("Поле '" + field + "' обязательно");
        }
        return s;
    }
}
