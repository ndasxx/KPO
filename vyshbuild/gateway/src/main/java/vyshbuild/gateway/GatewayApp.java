package vyshbuild.gateway;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import vyshbuild.common.Http;
import vyshbuild.common.Multipart;
import vyshbuild.common.SimpleJson;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class GatewayApp {

    private final ServiceClient store;
    private final ServiceClient analysis;

    public GatewayApp(ServiceClient store, ServiceClient analysis) {
        this.store = store;
        this.analysis = analysis;
    }

    public static void main(String[] args) throws IOException {
        int port = Integer.parseInt(System.getenv().getOrDefault("PORT", "8080"));
        String storeUrl = System.getenv().getOrDefault("STORE_URL", "http://localhost:8081");
        String analysisUrl = System.getenv().getOrDefault("ANALYSIS_URL", "http://localhost:8082");
        GatewayApp app = new GatewayApp(
                new ServiceClient("File Storing Service", storeUrl),
                new ServiceClient("File Analysis Service", analysisUrl));

        HttpServer server = HttpServer.create(new InetSocketAddress(port), 0);
        server.createContext("/", app::handle);
        server.start();
        System.out.println("API Gateway слушает порт " + port
                + ", store=" + storeUrl + ", analysis=" + analysisUrl);
    }

    private void handle(HttpExchange exchange) throws IOException {
        String method = exchange.getRequestMethod();
        String path = exchange.getRequestURI().getPath();
        try {
            if (method.equals("GET") && (path.equals("/") || path.equals("/index.html"))) {
                dashboard(exchange);
            } else if (method.equals("GET") && path.equals("/health")) {
                health(exchange);
            } else if (method.equals("POST") && path.equals("/api/submissions")) {
                submit(exchange);
            } else if (method.equals("POST") && path.startsWith("/api/submissions/")
                    && path.endsWith("/analyze")) {
                reanalyze(exchange);
            } else if (method.equals("GET") && path.equals("/api/submissions")) {
                listSubmissions(exchange);
            } else if (method.equals("GET") && path.startsWith("/api/assignments/")) {
                assignmentReports(exchange);
            } else if (method.equals("GET") && path.startsWith("/api/reports/") && path.endsWith("/card")) {
                reportCard(exchange);
            } else if (method.equals("GET") && path.startsWith("/api/reports/")) {
                getReport(exchange);
            } else if (method.equals("GET") && path.startsWith("/api/artifacts/")) {
                downloadArtifact(exchange);
            } else {
                Http.error(exchange, 404, "Неизвестный endpoint: " + method + " " + path);
            }
        } catch (ServiceClient.ServiceUnavailableException e) {
            unavailable(exchange, e, null);
        } catch (IllegalArgumentException e) {
            Http.error(exchange, 400, e.getMessage());
        } catch (Exception e) {
            Http.error(exchange, 500, "Внутренняя ошибка gateway: " + e.getMessage());
        }
    }


    @SuppressWarnings("unchecked")
    private void submit(HttpExchange exchange) throws IOException {
        byte[] body = Http.readBody(exchange);
        String contentType = exchange.getRequestHeaders().getFirst("Content-Type");

        ServiceClient.Response saved = store.post("/internal/artifacts", contentType, body);
        if (saved.status() != 201) {
            proxy(exchange, saved);
            return;
        }
        Map<String, Object> submission = (Map<String, Object>) SimpleJson.parse(saved.text());

        List<Multipart.Part> parts = Multipart.parse(body, contentType);
        Multipart.Part file = Multipart.find(parts, "file");

        ServiceClient.Response analyzed;
        try {
            analyzed = analysis.post("/internal/analyze", "application/json",
                    analyzeRequest(submission, file.content()));
        } catch (ServiceClient.ServiceUnavailableException e) {
            Map<String, Object> extra = new LinkedHashMap<>();
            extra.put("submissionId", submission.get("submissionId"));
            extra.put("hint", "Файл сохранён. Когда анализ оживёт: POST /api/submissions/"
                    + submission.get("submissionId") + "/analyze");
            unavailable(exchange, e, extra);
            return;
        }
        if (analyzed.status() != 200) {
            proxy(exchange, analyzed);
            return;
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("submission", submission);
        result.put("report", SimpleJson.parse(analyzed.text()));
        Http.json(exchange, 201, SimpleJson.write(result));
    }

    @SuppressWarnings("unchecked")
    private void reanalyze(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        String submissionId = path.substring("/api/submissions/".length(), path.length() - "/analyze".length());

        ServiceClient.Response submissionResponse = store.get("/internal/submissions/" + submissionId);
        if (submissionResponse.status() != 200) {
            proxy(exchange, submissionResponse);
            return;
        }
        Map<String, Object> submission = (Map<String, Object>) SimpleJson.parse(submissionResponse.text());

        ServiceClient.Response artifact = store.get("/internal/artifacts/" + submission.get("artifactId"));
        if (artifact.status() != 200) {
            proxy(exchange, artifact);
            return;
        }

        ServiceClient.Response analyzed = analysis.post("/internal/analyze", "application/json",
                analyzeRequest(submission, artifact.body()));
        proxy(exchange, analyzed);
    }

    private static byte[] analyzeRequest(Map<String, Object> submission, byte[] content) {
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("submissionId", submission.get("submissionId"));
        request.put("studentName", submission.get("studentName"));
        request.put("assignmentId", submission.get("assignmentId"));
        request.put("fileName", submission.get("fileName"));
        request.put("attempt", submission.get("attempt"));
        request.put("contentBase64", Base64.getEncoder().encodeToString(content));
        return SimpleJson.write(request).getBytes(StandardCharsets.UTF_8);
    }


    private void listSubmissions(HttpExchange exchange) throws IOException {
        String rawQuery = exchange.getRequestURI().getRawQuery();
        proxy(exchange, store.get("/internal/submissions" + (rawQuery == null ? "" : "?" + rawQuery)));
    }

    private void getReport(HttpExchange exchange) throws IOException {
        String reportId = Http.pathParam(exchange, "/api/reports/");
        proxy(exchange, analysis.get("/internal/reports/" + reportId));
    }

    private void downloadArtifact(HttpExchange exchange) throws IOException {
        String artifactId = Http.pathParam(exchange, "/api/artifacts/");
        proxy(exchange, store.get("/internal/artifacts/" + artifactId));
    }


    @SuppressWarnings("unchecked")
    private void assignmentReports(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        String assignmentId = path.substring("/api/assignments/".length(),
                path.endsWith("/reports") ? path.length() - "/reports".length() : path.length());
        String encoded = URLEncoder.encode(assignmentId, StandardCharsets.UTF_8);

        ServiceClient.Response submissionsResponse = store.get("/internal/submissions?assignmentId=" + encoded);
        if (submissionsResponse.status() != 200) {
            proxy(exchange, submissionsResponse);
            return;
        }
        ServiceClient.Response reportsResponse = analysis.get("/internal/reports?assignmentId=" + encoded);
        if (reportsResponse.status() != 200) {
            proxy(exchange, reportsResponse);
            return;
        }

        List<Map<String, Object>> submissions = (List<Map<String, Object>>) SimpleJson.parse(submissionsResponse.text());
        List<Map<String, Object>> reports = (List<Map<String, Object>>) SimpleJson.parse(reportsResponse.text());

        Map<String, Map<String, Object>> reportBySubmission = new LinkedHashMap<>();
        for (Map<String, Object> report : reports) {
            reportBySubmission.put((String) report.get("submissionId"), report);
        }

        List<Map<String, Object>> items = new ArrayList<>();
        int green = 0;
        int red = 0;
        int pending = 0;
        for (Map<String, Object> submission : submissions) {
            Map<String, Object> report = reportBySubmission.get(submission.get("submissionId"));
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("submissionId", submission.get("submissionId"));
            item.put("studentName", submission.get("studentName"));
            item.put("fileName", submission.get("fileName"));
            item.put("attempt", submission.get("attempt"));
            item.put("submittedAt", submission.get("submittedAt"));
            item.put("size", submission.get("size"));
            if (report == null) {
                item.put("status", "NO_REPORT");
                item.put("success", false);
                item.put("summary", "Анализ ещё не выполнялся");
                pending++;
            } else {
                item.put("status", report.get("status"));
                item.put("success", report.get("success"));
                item.put("summary", report.get("summary"));
                item.put("reportId", report.get("reportId"));
                if ("GREEN".equals(report.get("status"))) {
                    green++;
                } else {
                    red++;
                }
            }
            items.add(item);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("assignmentId", assignmentId);
        result.put("total", items.size());
        result.put("green", green);
        result.put("red", red);
        result.put("pending", pending);
        result.put("items", items);
        Http.json(exchange, 200, SimpleJson.write(result));
    }


    @SuppressWarnings("unchecked")
    private void reportCard(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        String reportId = path.substring("/api/reports/".length(), path.length() - "/card".length());
        ServiceClient.Response response = analysis.get("/internal/reports/" + reportId);
        if (response.status() != 200) {
            proxy(exchange, response);
            return;
        }
        Map<String, Object> report = (Map<String, Object>) SimpleJson.parse(response.text());
        Http.html(exchange, 200, ReportCard.render(report));
    }

    private void dashboard(HttpExchange exchange) throws IOException {
        try (InputStream in = getClass().getResourceAsStream("/static/index.html")) {
            if (in == null) {
                Http.error(exchange, 500, "index.html не найден в ресурсах");
                return;
            }
            Http.html(exchange, 200, new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }


    private void health(HttpExchange exchange) {
        Map<String, Object> status = new LinkedHashMap<>();
        status.put("gateway", "ok");
        status.put("store", ping(store));
        status.put("analysis", ping(analysis));
        try {
            Http.json(exchange, 200, SimpleJson.write(status));
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    private static String ping(ServiceClient client) {
        try {
            return client.get("/health").status() == 200 ? "ok" : "down";
        } catch (ServiceClient.ServiceUnavailableException e) {
            return "down";
        }
    }

    private static void proxy(HttpExchange exchange, ServiceClient.Response response) throws IOException {
        Http.bytes(exchange, response.status(), response.contentType(), response.body());
    }

    private static void unavailable(HttpExchange exchange,
                                    ServiceClient.ServiceUnavailableException e,
                                    Map<String, Object> extra) throws IOException {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("error", e.serviceName() + " сейчас недоступен. Попробуйте позже "
                + "или проверьте, что контейнер запущен (docker compose ps).");
        payload.put("service", e.serviceName());
        payload.put("reason", String.valueOf(e.getCause()));
        if (extra != null) {
            payload.putAll(extra);
        }
        Http.json(exchange, 503, SimpleJson.write(payload));
    }
}
