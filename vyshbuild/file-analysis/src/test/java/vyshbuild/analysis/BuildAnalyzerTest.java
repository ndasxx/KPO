package vyshbuild.analysis;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BuildAnalyzerTest {

    private static byte[] zipOf(Map<String, String> entries) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            for (Map.Entry<String, String> entry : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        return out.toByteArray();
    }

    private static boolean green(String fileName, byte[] data) {
        return BuildAnalyzer.success(BuildAnalyzer.analyze(fileName, data));
    }

    @Test
    void emptyFile_red() {
        List<Check> checks = BuildAnalyzer.analyze("project.zip", new byte[0]);
        assertFalse(BuildAnalyzer.success(checks));
    }

    @Test
    void zipWithJavaProject_green() throws IOException {
        byte[] zip = zipOf(Map.of(
                "project/pom.xml", "<project/>",
                "project/src/Main.java", "class Main { public static void main(String[] a) {} }"));
        assertTrue(green("project.zip", zip));
    }

    @Test
    void zipReadmeOnly_red() throws IOException {
        byte[] zip = zipOf(Map.of("README.md", "# Моё дз"));
        List<Check> checks = BuildAnalyzer.analyze("dz_final_final2.zip", zip);
        assertFalse(BuildAnalyzer.success(checks));
        assertTrue(checks.stream().anyMatch(c -> c.name().contains("исходный код") && !c.passed()));
    }

    @Test
    void brokenZip_red() {
        assertFalse(green("broken.zip", "это вообще не архив".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void zipWithoutBuildFileAndMain_red() throws IOException {
        byte[] zip = zipOf(Map.of("src/Helper.java", "class Helper { int x; }"));
        assertFalse(green("no-main.zip", zip));
    }

    @Test
    void zipWithMainButNoBuildFile_greenWithWarning() throws IOException {
        byte[] zip = zipOf(Map.of("Main.java", "class Main { public static void main(String[] a) {} }"));
        List<Check> checks = BuildAnalyzer.analyze("plain.zip", zip);
        assertTrue(BuildAnalyzer.success(checks));
        assertTrue(checks.stream().anyMatch(c -> !c.critical() && !c.passed()));
    }

    @Test
    void pythonProjectWithRequirements_green() throws IOException {
        byte[] zip = zipOf(Map.of(
                "requirements.txt", "requests",
                "app.py", "print('hello')"));
        assertTrue(green("python.zip", zip));
    }

    @Test
    void singleJavaFileWithMain_green() {
        byte[] file = "class Main { public static void main(String[] args) {} }".getBytes(StandardCharsets.UTF_8);
        assertTrue(green("Main.java", file));
    }

    @Test
    void singleJavaFileWithoutMain_red() {
        byte[] file = "class Helper { int x = 1; }".getBytes(StandardCharsets.UTF_8);
        assertFalse(green("Helper.java", file));
    }

    @Test
    void singleTextFile_red() {
        assertFalse(green("notes.txt", "просто текст".getBytes(StandardCharsets.UTF_8)));
    }
}
