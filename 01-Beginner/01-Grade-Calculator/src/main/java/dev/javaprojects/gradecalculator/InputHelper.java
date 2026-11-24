package dev.javaprojects.gradecalculator;

import java.io.PrintStream;
import java.util.Objects;
import java.util.Scanner;

/** Line-based interactive console reader that validates and re-prompts without stalling. */
public final class InputHelper {
  private final Scanner scanner;
  private final PrintStream out;

  /** Creates an input helper reading from {@code scanner} and writing prompts to {@code out}. */
  public InputHelper(Scanner scanner, PrintStream out) {
    this.scanner = Objects.requireNonNull(scanner, "scanner must not be null");
    this.out = Objects.requireNonNull(out, "out must not be null");
  }

  /** Prompts until a non-blank string is entered. */
  public String readNonBlankLine(String prompt) {
    while (true) {
      out.print(prompt);
      if (!scanner.hasNextLine()) {
        throw new InvalidGradeInputException("Unexpected end of input");
      }
      String line = scanner.nextLine().trim();
      if (!line.isEmpty()) {
        return line;
      }
      out.println("Input cannot be blank. Please try again.");
    }
  }

  /** Prompts until an integer within {@code [min, max]} is entered. */
  public int readIntInRange(String prompt, int min, int max) {
    while (true) {
      out.print(prompt);
      if (!scanner.hasNextLine()) {
        throw new InvalidGradeInputException("Unexpected end of input");
      }
      String raw = scanner.nextLine().trim();
      try {
        int value = Integer.parseInt(raw);
        if (value >= min && value <= max) {
          return value;
        }
        out.printf("Value must be between %d and %d.%n", min, max);
      } catch (NumberFormatException ex) {
        out.println("Invalid whole number. Please enter digits only.");
      }
    }
  }

  /**
   * Prompts for a decimal number within {@code [min, max]}, returning {@code defaultValue} on
   * blank input when {@code defaultValue != null}.
   */
  public double readDoubleInRange(
      String prompt, double min, boolean minInclusive, double max, Double defaultValue) {
    while (true) {
      out.print(prompt);
      if (!scanner.hasNextLine()) {
        throw new InvalidGradeInputException("Unexpected end of input");
      }
      String raw = scanner.nextLine().trim();
      if (raw.isEmpty() && defaultValue != null) {
        return defaultValue;
      }
      try {
        double value = Double.parseDouble(raw);
        boolean aboveMin = minInclusive ? value >= min : value > min;
        if (Double.isFinite(value) && aboveMin && value <= max) {
          return value;
        }
        out.printf("Value must be between %.2f and %.2f.%n", min, max);
      } catch (NumberFormatException ex) {
        out.println("Invalid numeric input. Please enter a valid number.");
      }
    }
  }

  /** Prompts for a yes/no confirmation. */
  public boolean readYesNo(String prompt) {
    while (true) {
      out.print(prompt);
      if (!scanner.hasNextLine()) {
        return false;
      }
      String raw = scanner.nextLine().trim().toLowerCase(java.util.Locale.ROOT);
      if ("y".equals(raw) || "yes".equals(raw)) {
        return true;
      }
      if ("n".equals(raw) || "no".equals(raw)) {
        return false;
      }
      out.println("Please enter 'y' or 'n'.");
    }
  }
}
