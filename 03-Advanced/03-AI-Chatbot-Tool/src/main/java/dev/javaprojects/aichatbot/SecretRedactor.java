package dev.javaprojects.aichatbot;

import java.util.Objects;
import java.util.regex.Pattern;

/** Redacts sensitive API keys and Bearer authorization headers cleanly from log lines. */
public final class SecretRedactor {
  private static final Pattern BEARER_PATTERN =
      Pattern.compile("(?i)(Authorization:\\s*Bearer|Bearer)\\s+[A-Za-z0-9._\\-+/=]+");

  private SecretRedactor() {}

  /** Scrubs {@code apiKey} and any Bearer tokens out of {@code message}. */
  public static String redact(String message, String apiKey) {
    if (message == null || message.isEmpty()) {
      return "";
    }
    String clean = BEARER_PATTERN.matcher(message).replaceAll("$1 ***REDACTED***");
    if (apiKey != null && !apiKey.isBlank()) {
      clean = clean.replace(apiKey.trim(), "***REDACTED***");
    }
    return clean;
  }

  /** Prevents printing raw secret value in {@code toString()} / diagnostic banners. */
  public static String maskKeyPreview(String apiKey) {
    Objects.requireNonNullElse(apiKey, "");
    if (apiKey == null || apiKey.isBlank()) {
      return "(none - MOCK mode)";
    }
    String trimmed = apiKey.trim();
    if (trimmed.length() <= 6) {
      return "***";
    }
    return trimmed.substring(0, 3) + "***" + trimmed.substring(trimmed.length() - 2);
  }
}
