package dev.javaprojects.numberwords;

import java.nio.charset.StandardCharsets;
import java.util.Scanner;

/**
 * Console CLI supporting integer-to-words, ordinals, words-to-integer, British {@code --and} mode,
 * and {@code --batch} stdin streaming.
 */
public final class Main {
  private Main() {}

  /** Entry point accepting {@code --and}, {@code --ordinal}, and {@code --batch} flags. */
  public static void main(String[] args) {
    boolean britishAnd = false;
    boolean ordinal = false;
    boolean batch = false;
    for (String arg : args) {
      switch (arg) {
        case "--and" -> britishAnd = true;
        case "--ordinal" -> ordinal = true;
        case "--batch" -> batch = true;
        case "--help", "-h" -> {
          printUsage();
          return;
        }
        default -> {
          System.err.println("Unknown flag: " + arg);
          printUsage();
          System.exit(1);
          return;
        }
      }
    }

    try (Scanner scanner = new Scanner(System.in, StandardCharsets.UTF_8)) {
      if (batch) {
        while (scanner.hasNextLine()) {
          String line = scanner.nextLine().trim();
          if (line.isEmpty()) {
            continue;
          }
          System.out.println(processInput(line, britishAnd, ordinal));
        }
        return;
      }

      System.out.println(
          "=== Number Word Converter ("
              + (britishAnd ? "British --and" : "Standard")
              + (ordinal ? ", Ordinal" : "")
              + ") ===");
      System.out.println("Enter an integer or English number phrase (or 'quit' to exit):");
      while (true) {
        System.out.print("> ");
        if (!scanner.hasNextLine()) {
          break;
        }
        String line = scanner.nextLine().trim();
        if ("quit".equalsIgnoreCase(line) || "exit".equalsIgnoreCase(line)) {
          System.out.println("Goodbye.");
          break;
        }
        if (!line.isEmpty()) {
          System.out.println(processInput(line, britishAnd, ordinal));
        }
      }
    }
  }

  static String processInput(String line, boolean britishAnd, boolean ordinal) {
    try {
      long value = Long.parseLong(line.replace(",", ""));
      return ordinal
          ? NumberWordConverter.toOrdinal(value, britishAnd)
          : NumberWordConverter.toWords(value, britishAnd);
    } catch (NumberFormatException notNumeric) {
      ParseResult parsed = NumberWordConverter.fromWords(line, britishAnd);
      if (parsed.success()) {
        return Long.toString(parsed.value());
      }
      return "Error: " + parsed.message();
    } catch (IllegalArgumentException outOfRange) {
      return "Error: " + outOfRange.getMessage();
    }
  }

  private static void printUsage() {
    System.out.println("Usage: number-word-converter [--and] [--ordinal] [--batch]");
  }
}
