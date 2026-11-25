package dev.javaprojects.emailvalidator;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Scanner;

/**
 * Console CLI for hand-written vs. regex email format validation, {@code --diff}, and batch files.
 */
public final class Main {
  private Main() {}

  /** Entry point supporting {@code --regex}, {@code --diff}, and {@code --batch <file>}. */
  public static void main(String[] args) {
    boolean regexMode = false;
    boolean diffMode = false;
    Path batchFile = null;

    for (int i = 0; i < args.length; i++) {
      switch (args[i]) {
        case "--regex" -> regexMode = true;
        case "--diff" -> diffMode = true;
        case "--batch" -> {
          if (i + 1 >= args.length) {
            System.err.println("Missing file path after --batch");
            System.exit(1);
            return;
          }
          batchFile = Path.of(args[++i]);
        }
        case "--help", "-h" -> {
          System.out.println(
              "Usage: email-format-validator [--regex] [--diff] [--batch <file>]");
          return;
        }
        default -> {
          System.err.println("Unknown flag: " + args[i]);
          System.exit(1);
          return;
        }
      }
    }

    if (batchFile != null) {
      runBatch(batchFile, regexMode, diffMode);
      return;
    }

    System.out.println("=== Email Format Validator ===");
    System.out.println(
        "Note: Valid syntax does not guarantee a deliverable mailbox; quoted local parts are"
            + " unsupported.");
    System.out.println("Enter email addresses (one per line, or 'quit' to exit):");

    try (Scanner scanner = new Scanner(System.in, StandardCharsets.UTF_8)) {
      while (true) {
        System.out.print("> ");
        if (!scanner.hasNextLine()) {
          break;
        }
        String line = scanner.nextLine();
        if ("quit".equalsIgnoreCase(line.trim()) || "exit".equalsIgnoreCase(line.trim())) {
          break;
        }
        ValidationResult hand = EmailValidator.validateHandWritten(line);
        ValidationResult rx = EmailValidator.validateRegex(line);
        if (diffMode) {
          if (hand.valid() != rx.valid()) {
            System.out.printf(
                "DIFF \"%s\" -> parser=%s (%s) | regex=%s%n",
                line, hand.valid(), hand.reasonCode(), rx.valid());
          } else {
            System.out.printf("AGREE (%s) \"%s\"%n", hand.valid(), line);
          }
        } else {
          ValidationResult active = regexMode ? rx : hand;
          System.out.printf(
              "%s [%s] %s%n",
              active.valid() ? "VALID" : "INVALID", active.reasonCode(), active.message());
        }
      }
    }
  }

  private static void runBatch(Path batchFile, boolean regexMode, boolean diffMode) {
    try {
      BatchEmailAuditor.AuditSummary summary = BatchEmailAuditor.auditFile(batchFile);
      for (BatchEmailAuditor.Entry entry : summary.entries()) {
        if (diffMode) {
          if (entry.differs()) {
            System.out.printf(
                "Line %d DIFF \"%s\" -> parser=%s (%s) | regex=%s%n",
                entry.lineNumber(),
                entry.address(),
                entry.parserResult().valid(),
                entry.parserResult().reasonCode(),
                entry.regexResult().valid());
          }
        } else {
          ValidationResult res = regexMode ? entry.regexResult() : entry.parserResult();
          System.out.printf(
              "Line %d [%s/%s] \"%s\" - %s%n",
              entry.lineNumber(),
              res.valid() ? "VALID" : "INVALID",
              res.reasonCode(),
              entry.address(),
              res.message());
        }
      }
      System.out.printf(
          "Summary: total=%d, valid(parser)=%d, invalid(parser)=%d, disagreements=%d%n",
          summary.total(), summary.validCount(), summary.invalidCount(), summary.diffCount());
    } catch (IOException ex) {
      System.err.println("Could not read batch file: " + ex.getMessage());
      System.exit(1);
    }
  }
}
