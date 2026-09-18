package com.faultai.service.debug;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.faultai.dto.document.ParsedDocumentResponse;
import java.io.BufferedWriter;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

/** Per-recognition, append-only debug trace. Failures in diagnostics never affect recognition. */
public final class DebugTrace implements AutoCloseable {
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private final String requestId;
    private final String fileName;
    private final BufferedWriter writer;

    private DebugTrace(String requestId, String fileName, BufferedWriter writer) {
        this.requestId = requestId; this.fileName = fileName; this.writer = writer;
    }

    public static DebugTrace start(ParsedDocumentResponse document) {
        return start(document.fileName());
    }

    public static DebugTrace start(String originalFileName) {
        try {
            String requestId = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
            String baseName = originalFileName == null ? "source" : originalFileName.replaceAll("[^A-Za-z0-9._-]+", "_");
            String fileName = STAMP.format(LocalDateTime.now()) + "_" + baseName + "_" + requestId + ".log";
            Path directory = Path.of("logs", "fault-ai-debug");
            Files.createDirectories(directory);
            BufferedWriter writer = Files.newBufferedWriter(directory.resolve(fileName), StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            return new DebugTrace(requestId, fileName, writer);
        } catch (Exception ignored) {
            return new DebugTrace("debug-unavailable", null, null);
        }
    }

    public String requestId() { return requestId; }
    public String fileName() { return fileName; }
    public boolean available() { return writer != null; }

    public synchronized void stage(int number, String name) {
        writeRaw("\n==============================\n[STAGE %02d] %s\n==============================\n".formatted(number, name));
    }

    public synchronized void line(String value) { writeRaw(value + "\n"); }

    public synchronized void json(String label, Object value, ObjectMapper mapper) {
        try { line(label + ":\n" + mapper.writerWithDefaultPrettyPrinter().writeValueAsString(value)); }
        catch (Exception exception) { line(label + ": <无法序列化: " + exception.getMessage() + ">"); }
    }

    public static String hostOnly(String baseUrl) {
        try { return URI.create(baseUrl).getHost(); } catch (Exception ignored) { return "invalid-url"; }
    }

    private void writeRaw(String text) {
        if (writer == null) return;
        try { writer.write("[requestId=" + requestId + "] " + text); writer.flush(); }
        catch (IOException ignored) { }
    }

    @Override public synchronized void close() {
        if (writer == null) return;
        try { writer.close(); } catch (IOException ignored) { }
    }
}
