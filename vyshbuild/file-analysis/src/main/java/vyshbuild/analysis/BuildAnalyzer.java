package vyshbuild.analysis;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public final class BuildAnalyzer {

    private static final Set<String> SOURCE_EXTENSIONS = Set.of(
            ".java", ".kt", ".py", ".js", ".ts", ".go", ".cs", ".c", ".cpp", ".h", ".rs");

    private static final Set<String> BUILD_FILES = Set.of(
            "pom.xml", "build.gradle", "build.gradle.kts", "settings.gradle", "build.xml",
            "package.json", "go.mod", "cargo.toml", "pyproject.toml", "requirements.txt",
            "setup.py", "makefile");

    private static final List<String> ENTRY_POINT_MARKERS = List.of(
            "public static void main", "static void main", "if __name__",
            "func main()", "static void Main", "fun main");

    private BuildAnalyzer() {
    }

    public static List<Check> analyze(String fileName, byte[] data) {
        List<Check> checks = new ArrayList<>();
        if (data.length == 0) {
            checks.add(new Check("Файл не пустой", true, false, "Файл 0 КБ, проверять нечего"));
            return checks;
        }
        checks.add(new Check("Файл не пустой", true, true, data.length + " байт"));

        if (looksLikeZip(fileName, data)) {
            analyzeZip(checks, data);
        } else {
            analyzeSingleFile(checks, fileName, data);
        }
        return checks;
    }

    public static boolean success(List<Check> checks) {
        return checks.stream().filter(Check::critical).allMatch(Check::passed);
    }

    public static String summarize(List<Check> checks) {
        if (success(checks)) {
            return "Билд зелёный: проект похож на собираемый, можно спать.";
        }
        List<String> reasons = checks.stream()
                .filter(c -> c.critical() && !c.passed())
                .map(c -> c.name() + " (" + c.message() + ")")
                .toList();
        return "Билд красный: " + String.join("; ", reasons);
    }

    private static boolean looksLikeZip(String fileName, byte[] data) {
        boolean byName = fileName != null && fileName.toLowerCase(Locale.ROOT).endsWith(".zip");
        boolean byMagic = data.length >= 4
                && data[0] == 'P' && data[1] == 'K' && data[2] == 3 && data[3] == 4;
        return byName || byMagic;
    }

    private static void analyzeZip(List<Check> checks, byte[] data) {
        int sources = 0;
        int files = 0;
        boolean buildFile = false;
        boolean entryPoint = false;
        boolean valid = true;
        String zipError = null;

        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(data))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (entry.isDirectory()) {
                    continue;
                }
                files++;
                String name = entry.getName();
                String shortName = name.substring(name.lastIndexOf('/') + 1);
                String lower = shortName.toLowerCase(Locale.ROOT);

                if (isSource(lower)) {
                    sources++;
                }
                if (BUILD_FILES.contains(lower) || lower.endsWith(".sln") || lower.endsWith(".csproj")) {
                    buildFile = true;
                }
                if (isSource(lower) && !entryPoint) {
                    String content = readUpTo(zip, 1024 * 1024);
                    if (hasEntryPointMarker(content)) {
                        entryPoint = true;
                    }
                }
            }
        } catch (IOException e) {
            valid = false;
            zipError = e.getMessage();
        }

        checks.add(new Check("Архив читается", true, valid,
                valid ? "Zip открывается, файлов внутри: " + files : "Битый архив: " + zipError));
        if (!valid) {
            return;
        }
        checks.add(new Check("В архиве есть исходный код", true, sources > 0,
                sources > 0 ? "Исходных файлов: " + sources
                        : "Исходников нет: похоже на архив из одного README"));
        checks.add(new Check("Есть сборочный файл или точка входа", true, buildFile || entryPoint,
                buildFile || entryPoint ? "Ок" : "Нет ни pom.xml/build.gradle/..., ни main"));
        checks.add(new Check("Сборочный файл (pom.xml, build.gradle, ...)", false, buildFile,
                buildFile ? "Найден" : "Не найден: сборка может быть ручной"));
        checks.add(new Check("Точка входа (main)", false, entryPoint,
                entryPoint ? "Найдена" : "Не найдена: возможно, это библиотека"));
    }


    private static void analyzeSingleFile(List<Check> checks, String fileName, byte[] data) {
        String lower = fileName == null ? "" : fileName.toLowerCase(Locale.ROOT);
        boolean source = isSource(lower);
        checks.add(new Check("Файл похож на исходный код", true, source,
                source ? "Расширение " + extension(lower)
                        : "Расширение не из списка исходников (.java, .py, .go, ...)"));
        if (!source) {
            return;
        }
        String content = new String(data, StandardCharsets.UTF_8);
        boolean entryPoint = hasEntryPointMarker(content);
        checks.add(new Check("Точка входа (main)", true, entryPoint,
                entryPoint ? "Найдена" : "В файле нет main, запускать нечего"));
    }


    private static boolean isSource(String lowerName) {
        return SOURCE_EXTENSIONS.contains(extension(lowerName));
    }

    private static String extension(String lowerName) {
        int dot = lowerName.lastIndexOf('.');
        return dot < 0 ? "" : lowerName.substring(dot);
    }

    private static boolean hasEntryPointMarker(String content) {
        String lower = content.toLowerCase(Locale.ROOT);
        return ENTRY_POINT_MARKERS.stream().anyMatch(marker -> lower.contains(marker.toLowerCase(Locale.ROOT)));
    }

    private static String readUpTo(ZipInputStream zip, int limit) throws IOException {
        byte[] bytes = zip.readNBytes(limit);
        return new String(bytes, StandardCharsets.UTF_8);
    }
}
