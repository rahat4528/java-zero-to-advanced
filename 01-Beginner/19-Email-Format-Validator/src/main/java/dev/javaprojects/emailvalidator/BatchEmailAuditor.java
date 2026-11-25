package dev.javaprojects.emailvalidator;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Batch validation and parser-vs-regex comparison helper. */
public final class BatchEmailAuditor {
  private BatchEmailAuditor() {}

  /** Evaluates every non-empty line in {@code filePath} using both parser and regex modes. */
  public static AuditSummary auditFile(Path filePath) throws IOException {
    Objects.requireNonNull(filePath, "filePath must not be null");
    List<String> lines = Files.readAllLines(filePath, StandardCharsets.UTF_8);
    List<Entry> entries = new ArrayList<>();
    int validCount = 0;
    int invalidCount = 0;
    int diffCount = 0;

    for (int i = 0; i < lines.size(); i++) {
      String line = lines.get(i);
      if (line.isBlank() || line.trim().startsWith("#")) {
        continue;
      }
      ValidationResult parserRes = EmailValidator.validateHandWritten(line);
      ValidationResult regexRes = EmailValidator.validateRegex(line);
      if (parserRes.valid()) {
        validCount++;
      } else {
        invalidCount++;
      }
      boolean differs = parserRes.valid() != regexRes.valid();
      if (differs) {
        diffCount++;
      }
      entries.add(new Entry(i + 1, line, parserRes, regexRes, differs));
    }
    return new AuditSummary(entries.size(), validCount, invalidCount, diffCount, entries);
  }

  /** Single batch line audit entry. */
  public record Entry(
      int lineNumber,
      String address,
      ValidationResult parserResult,
      ValidationResult regexResult,
      boolean differs) {}

  /** Summary counts and line details for a batch audit run. */
  public record AuditSummary(
      int total, int validCount, int invalidCount, int diffCount, List<Entry> entries) {
    /** Defensive copy of audit entries. */
    public AuditSummary {
      entries = List.copyOf(Objects.requireNonNull(entries, "entries must not be null"));
    }
  }
}
