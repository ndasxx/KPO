package vyshbuild.store;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class ArtifactStore {

    private final Path artifactsDir;
    private final Map<String, Submission> submissions = new LinkedHashMap<>();
    private final Map<String, String> artifactToSubmission = new HashMap<>();

    public ArtifactStore(Path dataDir) throws IOException {
        this.artifactsDir = dataDir.resolve("artifacts");
        Files.createDirectories(artifactsDir);
    }

    public synchronized Submission save(String studentName, String assignmentId,
                                        String fileName, byte[] content) throws IOException {
        String submissionId = UUID.randomUUID().toString();
        String artifactId = UUID.randomUUID().toString();
        Files.write(artifactsDir.resolve(artifactId), content);

        int attempt = (int) submissions.values().stream()
                .filter(s -> s.studentName().equals(studentName) && s.assignmentId().equals(assignmentId))
                .count() + 1;

        Submission submission = new Submission(submissionId, studentName, assignmentId,
                fileName, content.length, artifactId, attempt, Instant.now().toString());
        submissions.put(submissionId, submission);
        artifactToSubmission.put(artifactId, submissionId);
        return submission;
    }

    public synchronized Submission findSubmission(String submissionId) {
        return submissions.get(submissionId);
    }

    public synchronized Submission findByArtifact(String artifactId) {
        String submissionId = artifactToSubmission.get(artifactId);
        return submissionId == null ? null : submissions.get(submissionId);
    }

    public synchronized List<Submission> list(String assignmentId) {
        List<Submission> result = new ArrayList<>();
        for (Submission submission : submissions.values()) {
            if (assignmentId == null || submission.assignmentId().equals(assignmentId)) {
                result.add(submission);
            }
        }
        return result;
    }

    public byte[] readArtifact(String artifactId) throws IOException {
        Path path = artifactsDir.resolve(artifactId);
        if (!Files.exists(path)) {
            return null;
        }
        return Files.readAllBytes(path);
    }
}
