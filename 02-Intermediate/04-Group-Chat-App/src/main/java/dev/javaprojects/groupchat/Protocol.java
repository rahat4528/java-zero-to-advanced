package dev.javaprojects.groupchat;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;

/**
 * JSON protocol definitions and codec for the 4-byte length-prefixed chat wire format:
 * {@code {type, from, to, text, ts}}.
 */
public final class Protocol {
  private static final ObjectMapper MAPPER = new ObjectMapper();

  private Protocol() {}

  /** Protocol message types matching wire JSON strings. */
  public enum MessageType {
    @JsonProperty("hello")
    HELLO,
    @JsonProperty("msg")
    MSG,
    @JsonProperty("private")
    PRIVATE,
    @JsonProperty("list")
    LIST,
    @JsonProperty("nick")
    NICK,
    @JsonProperty("bye")
    BYE,
    @JsonProperty("error")
    ERROR
  }

  /** Immutable wire payload exchanged between chat clients and server. */
  public record ChatMessage(
      MessageType type, String from, String to, String text, String ts) {
    /** Ensures required type and timestamp defaults. */
    public ChatMessage {
      Objects.requireNonNull(type, "type must not be null");
      if (ts == null || ts.isBlank()) {
        ts = Instant.now().toString();
      }
    }

    /** Convenience factory stamping {@code Instant.now()}. */
    public static ChatMessage of(MessageType type, String from, String to, String text) {
      return new ChatMessage(type, from, to, text, Instant.now().toString());
    }
  }

  /** Serializes a {@link ChatMessage} into UTF-8 JSON bytes. */
  public static byte[] encodeJson(ChatMessage message) {
    Objects.requireNonNull(message, "message must not be null");
    try {
      return MAPPER.writeValueAsBytes(message);
    } catch (JsonProcessingException ex) {
      throw new ChatException("Failed to serialize chat message", ex);
    }
  }

  /** Parses UTF-8 JSON bytes into a validated {@link ChatMessage}. */
  public static ChatMessage decodeJson(byte[] payload) {
    Objects.requireNonNull(payload, "payload must not be null");
    if (payload.length == 0) {
      throw new ChatException("Empty JSON frame");
    }
    try {
      String raw = new String(payload, StandardCharsets.UTF_8);
      ChatMessage msg = MAPPER.readValue(raw, ChatMessage.class);
      if (msg == null || msg.type() == null) {
        throw new ChatException("Missing message type in JSON payload");
      }
      return msg;
    } catch (IOException | IllegalArgumentException ex) {
      throw new ChatException("Malformed JSON frame: " + ex.getMessage(), ex);
    }
  }

  /** Validates nickname format (non-blank, no whitespace, length 1..24). */
  public static String validateNickname(String nick) {
    if (nick == null) {
      throw new ChatException("Nickname cannot be null");
    }
    String clean = nick.trim();
    if (clean.isEmpty() || clean.length() > 24) {
      throw new ChatException("Nickname must be 1..24 characters");
    }
    for (int i = 0; i < clean.length(); i++) {
      if (Character.isWhitespace(clean.charAt(i))) {
        throw new ChatException("Nickname cannot contain whitespace");
      }
    }
    return clean;
  }

  /** Normalizes a nickname for case-insensitive uniqueness checks. */
  public static String normalizeNickKey(String nick) {
    return validateNickname(nick).toLowerCase(Locale.ROOT);
  }
}
