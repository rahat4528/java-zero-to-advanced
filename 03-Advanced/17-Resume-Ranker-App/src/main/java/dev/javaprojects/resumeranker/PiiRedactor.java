package dev.javaprojects.resumeranker;

import java.util.regex.Pattern;

/** Redacts candidate direct identifiers (name header, emails, phones, URLs) in {@code --blind} mode. */
public final class PiiRedactor {
  private static final Pattern EMAIL =
      Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
  private static final Pattern PHONE =
      Pattern.compile("(?:\\+?\\d{1,3}[\\s.-]?)?(?:\\(\\d{3}\\)|\\d{3})[\\s.-]?\\d{3}[\\s.-]?\\d{4}");
  private static final Pattern URL = Pattern.compile("https?://\\S+|www\\.\\S+");
  private static final Pattern NAME_PREFIX =
      Pattern.compile("(?im)^(?:name|candidate)\\s*:\\s*.+$");

  private PiiRedactor() {}

  /** Strips personal contact and top-line name headers cleanly prior to feature extraction. */
  public static String redact(String rawText) {
    if (rawText == null || rawText.isBlank()) {
      return "";
    }
    String text = NAME_PREFIX.matcher(rawText).replaceAll("[REDACTED_CANDIDATE]");
    text = EMAIL.matcher(text).replaceAll("[REDACTED_EMAIL]");
    text = PHONE.matcher(text).replaceAll("[REDACTED_PHONE]");
    text = URL.matcher(text).replaceAll("[REDACTED_URL]");

    // Also mask first non-blank line if it looks like a standalone 2-3 word candidate name header.
    String[] lines = text.split("\\R", -1);
    for (int i = 0; i < Math.min(3, lines.length); i++) {
      String trimmed = lines[i].trim();
      if (!trimmed.isEmpty() && trimmed.matches("^[A-Z][a-zA-Z'-]+(?:\\s+[A-Z][a-zA-Z'-]+){1,2}$")) {
        lines[i] = "[REDACTED_CANDIDATE]";
        break;
      }
    }
    return String.join("\n", lines);
  }
}
