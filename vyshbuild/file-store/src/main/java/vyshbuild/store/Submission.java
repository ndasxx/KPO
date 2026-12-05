package vyshbuild.store;

import vyshbuild.common.SimpleJson;

import java.util.LinkedHashMap;
import java.util.Map;

public record Submission(
        String submissionId,
        String studentName,
        String assignmentId,
        String fileName,
        long size,
        String artifactId,
        int attempt,
        String submittedAt) {

    public Map<String, Object> toMap() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("submissionId", submissionId);
        map.put("studentName", studentName);
        map.put("assignmentId", assignmentId);
        map.put("fileName", fileName);
        map.put("size", size);
        map.put("artifactId", artifactId);
        map.put("attempt", attempt);
        map.put("submittedAt", submittedAt);
        return map;
    }

    public String toJson() {
        return SimpleJson.write(toMap());
    }
}
