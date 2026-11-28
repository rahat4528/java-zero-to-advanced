package dev.javaprojects.compilerui;

import java.nio.file.Path;
import java.util.Objects;
import javax.tools.Diagnostic;

/** Structured compiler diagnostic produced from {@code javac} API or CLI output. */
public record DiagnosticItem(
    Severity severity,
    Path file,
    long line,
    long column,
    String code,
    String message) {

  /** Diagnostic severity tier. */
  public enum Severity {
    ERROR,
    WARNING,
    NOTE
  }

  /** Validates diagnostic fields cleanly. */
  public DiagnosticItem {
    Objects.requireNonNull(severity, "severity");
    Objects.requireNonNull(code, "code");
    Objects.requireNonNull(message, "message");
  }

  /** Maps a standard {@code javax.tools.Diagnostic.Kind} to {@link Severity}. */
  public static Severity fromKind(Diagnostic.Kind kind) {
    if (kind == Diagnostic.Kind.ERROR) {
      return Severity.ERROR;
    }
    if (kind == Diagnostic.Kind.WARNING || kind == Diagnostic.Kind.MANDATORY_WARNING) {
      return Severity.WARNING;
    }
    return Severity.NOTE;
  }

  /** Formats diagnostic for CLI output and tooltips. */
  public String formatShort() {
    String fileName = file == null ? "<unknown>" : String.valueOf(file.getFileName());
    return String.format("%s [%s:%d:%d] %s", severity, fileName, line, column, message);
  }
}
