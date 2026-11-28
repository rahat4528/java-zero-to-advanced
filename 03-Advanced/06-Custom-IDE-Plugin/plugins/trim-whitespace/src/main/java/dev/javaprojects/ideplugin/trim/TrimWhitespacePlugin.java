package dev.javaprojects.ideplugin.trim;

import dev.javaprojects.ideplugin.api.EditorPlugin;
import dev.javaprojects.ideplugin.api.HostApi;

/**
 * Sample plugin stripping trailing spaces/tabs per line and ensuring one trailing newline
 * cleanly.
 */
public final class TrimWhitespacePlugin implements EditorPlugin {
  private HostApi host;

  @Override
  public String id() {
    return "trim-whitespace";
  }

  @Override
  public void activate(HostApi host) {
    this.host = host;
    host.registerCommand("trim-whitespace.run", "Trim Trailing Whitespace", this::execute);
    host.log("TrimWhitespacePlugin activated.");
  }

  @Override
  public void deactivate() {
    this.host = null;
  }

  /** Strips trailing horizontal whitespace from each line and ensures one final newline. */
  public static String trimAndTerminate(String raw) {
    if (raw == null || raw.isEmpty()) {
      return "\n";
    }
    String normalized = raw.replace("\r\n", "\n").replace("\r", "\n");
    String[] lines = normalized.split("\n", -1);
    final StringBuilder sb = new StringBuilder();
    for (int idx = 0; idx < lines.length; idx++) {
      String stripped = stripTrailingSpacesAndTabs(lines[idx]);
      if (idx > 0) {
        sb.append('\n');
      }
      sb.append(stripped);
    }
    String result = sb.toString();
    while (result.endsWith("\n\n")) {
      result = result.substring(0, result.length() - 1);
    }
    if (!result.endsWith("\n")) {
      result = result + "\n";
    }
    return result;
  }

  private static String stripTrailingSpacesAndTabs(String line) {
    int end = line.length();
    while (end > 0) {
      char ch = line.charAt(end - 1);
      if (ch == ' ' || ch == '\t') {
        end--;
      } else {
        break;
      }
    }
    return line.substring(0, end);
  }

  private void execute() {
    if (host == null) {
      return;
    }
    String before = host.getText();
    String after = trimAndTerminate(before);
    if (!after.equals(before)) {
      host.replaceRange(0, before.length(), after);
      host.log("Trimmed trailing whitespace cleanly.");
    }
  }
}
