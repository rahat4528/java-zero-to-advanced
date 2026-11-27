package dev.javaprojects.aichatbot;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * Incremental Server-Sent Events (SSE) parser reconstructing arbitrary UTF-8 network chunk splits
 * and extracting OpenAI-style {@code choices[0].delta.content} tokens cleanly.
 */
public final class SseParser {
  private static final ObjectMapper MAPPER = new ObjectMapper();

  private final StringBuilder lineBuffer = new StringBuilder();
  private final StringBuilder dataBuffer = new StringBuilder();
  private final StringBuilder fullContent = new StringBuilder();
  private boolean done;

  /** Feeds an arbitrary network byte/character chunk (may split lines or JSON payloads). */
  public void feedChunk(String chunk, Consumer<String> onDelta) {
    Objects.requireNonNull(onDelta, "onDelta");
    if (chunk == null || chunk.isEmpty() || done) {
      return;
    }
    for (int index = 0; index < chunk.length(); index++) {
      char ch = chunk.charAt(index);
      if (ch == '\r') {
        continue;
      }
      if (ch == '\n') {
        String completeLine = lineBuffer.toString();
        lineBuffer.setLength(0);
        processLine(completeLine, onDelta);
      } else {
        lineBuffer.append(ch);
      }
    }
  }

  /** Consumes an entire stream of lines (such as {@code BodyHandlers.ofLines()}) until EOF/[DONE]. */
  public String consumeLines(Stream<String> lines, Consumer<String> onDelta) {
    Objects.requireNonNull(lines, "lines");
    Objects.requireNonNull(onDelta, "onDelta");
    lines.forEach(line -> processLine(line, onDelta));
    finish(onDelta);
    return fullContent.toString();
  }

  /** Flushes any trailing buffered frame when stream reaches EOF without final blank line. */
  public void finish(Consumer<String> onDelta) {
    if (lineBuffer.length() > 0) {
      String tail = lineBuffer.toString();
      lineBuffer.setLength(0);
      processLine(tail, onDelta);
    }
    flushEvent(onDelta);
  }

  /** Returns complete accumulated assistant reply text cleanly. */
  public String accumulatedContent() {
    return fullContent.toString();
  }

  /** Returns whether {@code data: [DONE]} termination sentinel was observed. */
  public boolean isDone() {
    return done;
  }

  private void processLine(String rawLine, Consumer<String> onDelta) {
    if (done) {
      return;
    }
    String line = rawLine.endsWith("\r") ? rawLine.substring(0, rawLine.length() - 1) : rawLine;
    if (line.isEmpty()) {
      flushEvent(onDelta);
      return;
    }
    if (line.startsWith(":")) {
      return; // SSE keepalive comment
    }
    if (line.startsWith("data:")) {
      String payload = line.substring("data:".length());
      if (payload.startsWith(" ")) {
        payload = payload.substring(1);
      }
      if (dataBuffer.length() > 0) {
        dataBuffer.append('\n');
      }
      dataBuffer.append(payload);
    }
  }

  private void flushEvent(Consumer<String> onDelta) {
    if (dataBuffer.length() == 0) {
      return;
    }
    String data = dataBuffer.toString().trim();
    dataBuffer.setLength(0);
    if (data.isEmpty()) {
      return;
    }
    if ("[DONE]".equals(data)) {
      done = true;
      return;
    }
    try {
      JsonNode root = MAPPER.readTree(data);
      JsonNode choices = root.get("choices");
      if (choices != null && choices.isArray() && !choices.isEmpty()) {
        JsonNode delta = choices.get(0).path("delta");
        JsonNode contentNode = delta.get("content");
        if (contentNode != null && contentNode.isTextual()) {
          String piece = contentNode.asText();
          fullContent.append(piece);
          onDelta.accept(piece);
        } else {
          JsonNode fallbackMsg = choices.get(0).path("message").get("content");
          if (fallbackMsg != null && fallbackMsg.isTextual()) {
            String piece = fallbackMsg.asText();
            fullContent.append(piece);
            onDelta.accept(piece);
          }
        }
      }
    } catch (IOException ex) {
      throw new ChatbotException("Malformed SSE JSON frame: " + ex.getMessage(), ex);
    }
  }
}
