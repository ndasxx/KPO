package vyshbuild.common;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public final class Multipart {

    public record Part(String name, String filename, byte[] content) {

        public String text() {
            return new String(content, StandardCharsets.UTF_8);
        }
    }

    private Multipart() {
    }

    public static List<Part> parse(byte[] body, String contentType) {
        String boundary = boundaryOf(contentType);
        if (boundary == null) {
            throw new IllegalArgumentException("Ожидался multipart/form-data с boundary");
        }
        byte[] delimiter = ("--" + boundary).getBytes(StandardCharsets.ISO_8859_1);
        List<Part> parts = new ArrayList<>();

        int pos = indexOf(body, delimiter, 0);
        if (pos < 0) {
            throw new IllegalArgumentException("В теле запроса нет boundary");
        }
        while (true) {
            int afterDelimiter = pos + delimiter.length;
            if (afterDelimiter + 2 <= body.length
                    && body[afterDelimiter] == '-' && body[afterDelimiter + 1] == '-') {
                break;
            }
            int headersStart = afterDelimiter + 2;
            byte[] doubleCrlf = "\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1);
            int headersEnd = indexOf(body, doubleCrlf, headersStart);
            if (headersEnd < 0) {
                throw new IllegalArgumentException("Битая multipart-часть: нет конца заголовков");
            }
            String headers = new String(body, headersStart, headersEnd - headersStart, StandardCharsets.UTF_8);
            int contentStart = headersEnd + doubleCrlf.length;

            byte[] nextDelimiter = new byte[delimiter.length + 2];
            nextDelimiter[0] = '\r';
            nextDelimiter[1] = '\n';
            System.arraycopy(delimiter, 0, nextDelimiter, 2, delimiter.length);
            int contentEnd = indexOf(body, nextDelimiter, contentStart);
            if (contentEnd < 0) {
                throw new IllegalArgumentException("Битая multipart-часть: нет закрывающего boundary");
            }

            byte[] content = new byte[contentEnd - contentStart];
            System.arraycopy(body, contentStart, content, 0, content.length);
            parts.add(new Part(param(headers, "name"), param(headers, "filename"), content));

            pos = contentEnd + 2;
        }
        return parts;
    }

    public static Part find(List<Part> parts, String name) {
        return parts.stream().filter(p -> name.equals(p.name())).findFirst().orElse(null);
    }

    private static String boundaryOf(String contentType) {
        if (contentType == null) {
            return null;
        }
        for (String token : contentType.split(";")) {
            String trimmed = token.trim();
            if (trimmed.startsWith("boundary=")) {
                String value = trimmed.substring("boundary=".length());
                return value.startsWith("\"") && value.endsWith("\"")
                        ? value.substring(1, value.length() - 1)
                        : value;
            }
        }
        return null;
    }

    private static String param(String headers, String param) {
        String needle = param + "=\"";
        int start = headers.indexOf(needle);
        if (start < 0) {
            return null;
        }
        start += needle.length();
        int end = headers.indexOf('"', start);
        return end < 0 ? null : headers.substring(start, end);
    }

    private static int indexOf(byte[] haystack, byte[] needle, int from) {
        outer:
        for (int i = Math.max(from, 0); i <= haystack.length - needle.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (haystack[i + j] != needle[j]) {
                    continue outer;
                }
            }
            return i;
        }
        return -1;
    }
}
