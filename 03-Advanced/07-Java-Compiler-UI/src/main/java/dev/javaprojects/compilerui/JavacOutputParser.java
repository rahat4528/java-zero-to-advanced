package dev.javaprojects.compilerui;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Parses CLI {@code javac} output into structured {@link DiagnosticItem} records. */
public final class JavacOutputParser {
  private static final Pattern DIAG_HEADER =
      Pattern.compile("^(.*?\\.java):(\\d+):(?:\\s*(\\d+):)?\\s*(error|warning|note):\\s*(.+)$");
  private static final Pattern SUMMARY_COUNT =
      Pattern.compile("^\\d+\\s+(error|warning)s?$");

  private JavacOutputParser() {}

  /** Parses multi-line stdout/stderr text produced by {@code javac}. */
  public static List<DiagnosticItem> parse(String output) {
    Objects.requireNonNull(output, "output");
    List<DiagnosticItem> items = new ArrayList<>();
    String[] lines = output.split("\\R", -1);
    DiagnosticItem pending = null;
    int caretCol = -1;

    for (String line : lines) {
      Matcher matcher = DIAG_HEADER.matcher(line);
      if (matcher.matches()) {
        if (pending != null) {
          items.add(finalizePending(pending, caretCol));
        }
        caretCol = -1;
        Path path = Path.of(matcher.group(1).trim());
        long lineNo = Long.parseLong(matcher.group(2));
        String colStr = matcher.group(3);
        long colNo = colStr == null ? 1L : Long.parseLong(colStr);
        DiagnosticItem.Severity severity = parseSeverity(matcher.group(4));
        String message = matcher.group(5).trim();
        pending = new DiagnosticItem(severity, path, lineNo, colNo, "cli.javac", message);
        continue;
      }

      if (line.startsWith("Note: ")) {
        if (pending != null) {
          items.add(finalizePending(pending, caretCol));
          pending = null;
          caretCol = -1;
        }
        items.add(
            new DiagnosticItem(
                DiagnosticItem.Severity.NOTE,
                null,
                0L,
                0L,
                "cli.javac.note",
                line.substring("Note: ".length()).trim()));
        continue;
      }

      if (SUMMARY_COUNT.matcher(line.trim()).matches()) {
        if (pending != null) {
          items.add(finalizePending(pending, caretCol));
          pending = null;
          caretCol = -1;
        }
        continue;
      }

      if (pending != null && caretCol < 0) {
        int caretIdx = line.indexOf('^');
        if (caretIdx >= 0 && line.substring(0, caretIdx).isBlank()) {
          caretCol = caretIdx + 1;
        }
      }
    }

    if (pending != null) {
      items.add(finalizePending(pending, caretCol));
    }
    return List.copyOf(items);
  }

  private static DiagnosticItem finalizePending(DiagnosticItem pending, int caretCol) {
    if (pending.column() <= 1L && caretCol > 1) {
      return new DiagnosticItem(
          pending.severity(),
          pending.file(),
          pending.line(),
          caretCol,
          pending.code(),
          pending.message());
    }
    return pending;
  }

  private static DiagnosticItem.Severity parseSeverity(String raw) {
    return switch (raw.toLowerCase(Locale.ROOT)) {
      case "error" -> DiagnosticItem.Severity.ERROR;
      case "warning" -> DiagnosticItem.Severity.WARNING;
      default -> DiagnosticItem.Severity.NOTE;
    };
  }
}
