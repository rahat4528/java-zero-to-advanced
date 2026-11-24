package dev.javaprojects.offlinechat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Persists timestamped chat history to {@code chat_history.txt} in UTF-8 format. */
public final class HistoryStore {
  private static final System.Logger LOGGER = System.getLogger(HistoryStore.class.getName());
  private final Path historyPath;

  /** Creates a history store backed by {@code historyPath}. */
  public HistoryStore(Path historyPath) {
    this.historyPath = Objects.requireNonNull(historyPath, "historyPath must not be null");
  }

  /** Loads saved messages from disk, skipping malformed lines without crashing. */
  public List<Message> load() throws IOException {
    if (!Files.exists(historyPath)) {
      return List.of();
    }
    List<String> lines = Files.readAllLines(historyPath, StandardCharsets.UTF_8);
    List<Message> messages = new ArrayList<>();
    for (int i = 0; i < lines.size(); i++) {
      String line = lines.get(i);
      if (line.isBlank()) {
        continue;
      }
      String[] parts = line.split("\\|", 3);
      if (parts.length != 3) {
        LOGGER.log(
            System.Logger.Level.WARNING, "Skipping corrupt history line {0}", i + 1);
        continue;
      }
      try {
        Instant ts = Instant.parse(parts[0].trim());
        String sender = unescape(parts[1]);
        String text = unescape(parts[2]);
        messages.add(new Message(ts, sender, text));
      } catch (RuntimeException ex) {
        LOGGER.log(
            System.Logger.Level.WARNING, "Skipping invalid history line {0}", i + 1);
      }
    }
    return List.copyOf(messages);
  }

  /** Saves all messages in order to {@code historyPath}. */
  public void save(List<Message> messages) throws IOException {
    Objects.requireNonNull(messages, "messages must not be null");
    Path parent = historyPath.toAbsolutePath().getParent();
    if (parent != null) {
      Files.createDirectories(parent);
    }
    List<String> lines = new ArrayList<>(messages.size());
    for (Message m : messages) {
      lines.add(m.timestamp() + "|" + escape(m.sender()) + "|" + escape(m.text()));
    }
    Files.write(historyPath, lines, StandardCharsets.UTF_8);
  }

  private static String escape(String text) {
    return text.replace("\\", "\\\\")
        .replace("|", "\\p")
        .replace("\r", "")
        .replace("\n", "\\n");
  }

  private static String unescape(String raw) {
    StringBuilder sb = new StringBuilder(raw.length());
    for (int i = 0; i < raw.length(); i++) {
      char ch = raw.charAt(i);
      if (ch == '\\' && i + 1 < raw.length()) {
        char next = raw.charAt(i + 1);
        if (next == '\\') {
          sb.append('\\');
          i++;
        } else if (next == 'p') {
          sb.append('|');
          i++;
        } else if (next == 'n') {
          sb.append('\n');
          i++;
        } else {
          sb.append(ch);
        }
      } else {
        sb.append(ch);
      }
    }
    return sb.toString();
  }
}
