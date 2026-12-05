package vyshbuild.analysis;

import vyshbuild.common.SimpleJson;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public record BuildReport(
        String reportId,
        String submissionId,
        String studentName,
        String assignmentId,
        String fileName,
        int attempt,
        String status,
        boolean success,
        String summary,
        String createdAt,
        List<Check> checks) {

    public Map<String, Object> toMap() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("reportId", reportId);
        map.put("submissionId", submissionId);
        map.put("studentName", studentName);
        map.put("assignmentId", assignmentId);
        map.put("fileName", fileName);
        map.put("attempt", attempt);
        map.put("status", status);
        map.put("success", success);
        map.put("summary", summary);
        map.put("createdAt", createdAt);
        map.put("checks", checks.stream().map(Check::toMap).toList());
        return map;
    }

    public String toJson() {
        return SimpleJson.write(toMap());
    }
}
