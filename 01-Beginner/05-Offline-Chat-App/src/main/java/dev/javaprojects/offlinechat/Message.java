package dev.javaprojects.offlinechat;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Objects;

/** Timestamped chat message exchanged between the user and the offline bot. */
public record Message(Instant timestamp, String sender, String text) {
  private static final DateTimeFormatter DISPLAY_FMT =
      DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT);

  /** Validates non-null message fields. */
  public Message {
    Objects.requireNonNull(timestamp, "timestamp must not be null");
    Objects.requireNonNull(sender, "sender must not be null");
    Objects.requireNonNull(text, "text must not be null");
    sender = sender.trim();
    if (sender.isEmpty()) {
      throw new IllegalArgumentException("sender must not be blank");
    }
  }

  /** Renders the message for terminal display in {@code zone}. */
  public String formatDisplay(ZoneId zone) {
    Objects.requireNonNull(zone, "zone must not be null");
    return "[" + DISPLAY_FMT.format(timestamp.atZone(zone)) + "] " + sender + ": " + text;
  }
}
