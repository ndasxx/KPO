package vyshbuild.common;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class MultipartTest {

    @Test
    void parsesTextFieldsAndBinaryFile() {
        String boundary = "----testboundary123";
        byte[] fileContent = new byte[]{80, 75, 3, 4, 13, 10, 13, 10, 0, 1, 2};

        String head = "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"student\"\r\n\r\n"
                + "Сиротина Дарья\r\n"
                + "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"assignmentId\"\r\n\r\n"
                + "ДЗ-1\r\n"
                + "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"file\"; filename=\"project.zip\"\r\n"
                + "Content-Type: application/zip\r\n\r\n";
        String tail = "\r\n--" + boundary + "--\r\n";

        byte[] body = new byte[head.getBytes(StandardCharsets.UTF_8).length + fileContent.length
                + tail.getBytes(StandardCharsets.UTF_8).length];
        int pos = 0;
        for (byte b : head.getBytes(StandardCharsets.UTF_8)) body[pos++] = b;
        for (byte b : fileContent) body[pos++] = b;
        for (byte b : tail.getBytes(StandardCharsets.UTF_8)) body[pos++] = b;

        List<Multipart.Part> parts = Multipart.parse(body,
                "multipart/form-data; boundary=" + boundary);

        assertEquals(3, parts.size());
        assertEquals("Сиротина Дарья", Multipart.find(parts, "student").text());
        assertEquals("ДЗ-1", Multipart.find(parts, "assignmentId").text());
        Multipart.Part file = Multipart.find(parts, "file");
        assertNotNull(file);
        assertEquals("project.zip", file.filename());
        assertArrayEquals(fileContent, file.content());
        assertNull(Multipart.find(parts, "nonexistent"));
    }
}
