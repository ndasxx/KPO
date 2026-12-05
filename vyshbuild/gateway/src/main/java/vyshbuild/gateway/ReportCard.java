package vyshbuild.gateway;

import java.util.List;
import java.util.Map;

final class ReportCard {

    private ReportCard() {
    }

    @SuppressWarnings("unchecked")
    static String render(Map<String, Object> report) {
        boolean green = "GREEN".equals(report.get("status"));
        String color = green ? "#1a7f37" : "#cf222e";
        String emoji = green ? "&#9989;" : "&#10060;";

        StringBuilder checks = new StringBuilder();
        Object checksObj = report.get("checks");
        if (checksObj instanceof List<?> list) {
            for (Object item : list) {
                Map<String, Object> check = (Map<String, Object>) item;
                boolean passed = Boolean.TRUE.equals(check.get("passed"));
                boolean critical = Boolean.TRUE.equals(check.get("critical"));
                checks.append("<tr>")
                        .append("<td>").append(passed ? "&#9989;" : (critical ? "&#10060;" : "&#9888;&#65039;")).append("</td>")
                        .append("<td>").append(escape(String.valueOf(check.get("name"))))
                        .append(critical ? "" : " <span class='warn'>(предупреждение)</span>").append("</td>")
                        .append("<td>").append(escape(String.valueOf(check.get("message")))).append("</td>")
                        .append("</tr>");
            }
        }

        return """
                <!doctype html>
                <html lang="ru"><head><meta charset="utf-8"><title>ВышBuild: карточка билда</title>
                <style>
                  body { font-family: -apple-system, 'Segoe UI', sans-serif; background: #f6f8fa;
                         display: flex; justify-content: center; padding: 40px; }
                  .card { background: white; border-radius: 12px; padding: 32px; max-width: 720px;
                          width: 100%%; box-shadow: 0 4px 16px rgba(0,0,0,.08); border-top: 6px solid %s; }
                  h1 { margin: 0 0 4px; font-size: 22px; }
                  .status { font-size: 34px; font-weight: 700; color: %s; margin: 16px 0; }
                  table { border-collapse: collapse; width: 100%%; margin-top: 16px; font-size: 14px; }
                  td { border-bottom: 1px solid #eaecef; padding: 8px; vertical-align: top; }
                  .meta { color: #57606a; font-size: 14px; }
                  .warn { color: #9a6700; font-size: 12px; }
                  a { color: #0969da; }
                </style></head><body>
                <div class="card">
                  <h1>ВышBuild</h1>
                  <div class="meta">«Если зелёное, можно спать»</div>
                  <div class="status">%s %s</div>
                  <p>%s</p>
                  <p class="meta">Студент: <b>%s</b> · Задание: %s · Попытка: %s<br>
                     Файл: %s<br>Отчёт: %s<br>Время: %s</p>
                  <table>%s</table>
                  <p><a href="/">&#8592; На главную</a></p>
                </div>
                </body></html>
                """.formatted(color, color, emoji, green ? "GREEN" : "RED",
                escape(String.valueOf(report.get("summary"))),
                escape(String.valueOf(report.get("studentName"))),
                escape(String.valueOf(report.get("assignmentId"))),
                escape(String.valueOf(report.get("attempt"))),
                escape(String.valueOf(report.get("fileName"))),
                escape(String.valueOf(report.get("reportId"))),
                escape(String.valueOf(report.get("createdAt"))),
                checks);
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
