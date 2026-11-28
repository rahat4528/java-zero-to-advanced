package dev.javaprojects.ideplugin.todofinder;

import dev.javaprojects.ideplugin.api.EditorPlugin;
import dev.javaprojects.ideplugin.api.HostApi;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Sample plugin scanning active text for {@code TODO} and {@code FIXME} markers cleanly. */
public final class TodoFinderPlugin implements EditorPlugin {
  /** Single discovered marker location (1-based line + trimmed line snippet). */
  public record TodoHit(int lineNumber, String text) {}

  private HostApi host;

  @Override
  public String id() {
    return "todo-finder";
  }

  @Override
  public void activate(HostApi host) {
    this.host = host;
    host.registerCommand("todo-finder.scan", "Find TODO / FIXME", this::scanAndReport);
    host.log("TodoFinderPlugin activated.");
  }

  @Override
  public void deactivate() {
    this.host = null;
  }

  /** Extracts 1-based TODO/FIXME lines from raw buffer text cleanly. */
  public static List<TodoHit> findTodos(String text) {
    if (text == null || text.isEmpty()) {
      return List.of();
    }
    String[] lines = text.split("\n", -1);
    final List<TodoHit> hits = new ArrayList<>();
    for (int idx = 0; idx < lines.length; idx++) {
      String upper = lines[idx].toUpperCase(Locale.ROOT);
      if (upper.contains("TODO") || upper.contains("FIXME")) {
        hits.add(new TodoHit(idx + 1, lines[idx].trim()));
      }
    }
    return List.copyOf(hits);
  }

  private void scanAndReport() {
    if (host == null) {
      return;
    }
    List<TodoHit> hits = findTodos(host.getText());
    if (hits.isEmpty()) {
      host.showMessage("TODO Finder", "No TODO or FIXME markers found.");
      return;
    }
    final StringBuilder summary = new StringBuilder();
    for (TodoHit hit : hits) {
      summary.append("Line ").append(hit.lineNumber()).append(": ").append(hit.text()).append('\n');
    }
    host.log("Found " + hits.size() + " TODO/FIXME item(s).");
    host.jumpToLine(hits.get(0).lineNumber());
    host.showMessage("TODO / FIXME Matches (" + hits.size() + ")", summary.toString().trim());
  }
}
