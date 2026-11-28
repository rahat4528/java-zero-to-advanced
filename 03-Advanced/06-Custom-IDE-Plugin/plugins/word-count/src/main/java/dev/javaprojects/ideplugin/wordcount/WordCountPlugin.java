package dev.javaprojects.ideplugin.wordcount;

import dev.javaprojects.ideplugin.api.EditorPlugin;
import dev.javaprojects.ideplugin.api.HostApi;

/** Sample plugin counting characters, whitespace-delimited words, and lines cleanly. */
public final class WordCountPlugin implements EditorPlugin {
  /** Word/line/char tally record returned by pure analysis helper. */
  public record Stats(int lines, int words, int chars) {}

  private HostApi host;

  @Override
  public String id() {
    return "word-count";
  }

  @Override
  public void activate(HostApi host) {
    this.host = host;
    host.registerCommand("word-count.show", "Word Count", this::execute);
    host.log("WordCountPlugin activated.");
  }

  @Override
  public void deactivate() {
    this.host = null;
  }

  /** Computes character, word, and line counts cleanly. */
  public static Stats count(String text) {
    if (text == null || text.isEmpty()) {
      return new Stats(1, 0, 0);
    }
    int lines = text.split("\n", -1).length;
    String trimmed = text.trim();
    int words = trimmed.isEmpty() ? 0 : trimmed.split("\\s+").length;
    return new Stats(lines, words, text.length());
  }

  private void execute() {
    if (host == null) {
      return;
    }
    Stats s = count(host.getText());
    String msg = "Lines: " + s.lines() + " | Words: " + s.words() + " | Chars: " + s.chars();
    host.log(msg);
    host.showMessage("Word Count", msg);
  }
}
