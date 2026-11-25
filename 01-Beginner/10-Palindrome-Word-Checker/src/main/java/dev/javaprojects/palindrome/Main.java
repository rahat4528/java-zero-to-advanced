package dev.javaprojects.palindrome;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Scanner;

/** Console CLI for palindrome inspection, longest substring analysis, and file batch checking. */
public final class Main {
  private static final System.Logger LOGGER = System.getLogger(Main.class.getName());

  private Main() {}

  /** Entry point supporting interactive mode or {@code --batch <file> [--strict]}. */
  public static void main(String[] args) {
    if (args.length > 0 && "--batch".equals(args[0])) {
      if (args.length < 2) {
        System.err.println("Usage: palindrome-word-checker --batch <file> [--strict]");
        System.exit(1);
        return;
      }
      boolean strict = args.length > 2 && "--strict".equals(args[2]);
      runBatch(Path.of(args[1]), strict);
      return;
    }

    try (Scanner scanner = new Scanner(System.in, StandardCharsets.UTF_8)) {
      boolean running = true;
      while (running) {
        printMenu();
        if (!scanner.hasNextLine()) {
          break;
        }
        String choice = scanner.nextLine().trim();
        switch (choice) {
          case "1" -> checkInteractive(scanner, false);
          case "2" -> checkInteractive(scanner, true);
          case "3" -> longestSubstringInteractive(scanner);
          case "4" -> countWordsInteractive(scanner);
          case "5" -> {
            System.out.print("File path: ");
            if (scanner.hasNextLine()) {
              String pathStr = scanner.nextLine().trim();
              System.out.print("Strict mode? (y/n): ");
              boolean strict =
                  scanner.hasNextLine() && "y".equalsIgnoreCase(scanner.nextLine().trim());
              runBatch(Path.of(pathStr), strict);
            }
          }
          case "6", "q", "Q" -> running = false;
          default -> System.out.println("Unknown option. Choose 1-6.");
        }
      }
      System.out.println("Goodbye.");
    }
  }

  private static void checkInteractive(Scanner scanner, boolean strict) {
    System.out.print("Enter text: ");
    if (!scanner.hasNextLine()) {
      return;
    }
    String text = scanner.nextLine();
    PalindromeResult res = PalindromeChecker.isPalindrome(text, strict);
    System.out.println("Mode    : " + (strict ? "strict" : "relaxed"));
    System.out.println("Cleaned : \"" + res.cleaned() + "\"");
    System.out.println("Result  : " + res.palindrome() + " (" + res.message() + ")");
  }

  private static void longestSubstringInteractive(Scanner scanner) {
    System.out.print("Enter text: ");
    if (!scanner.hasNextLine()) {
      return;
    }
    String text = scanner.nextLine();
    System.out.println(
        "Longest palindromic substring: \""
            + PalindromeChecker.longestPalindromicSubstring(text)
            + "\"");
  }

  private static void countWordsInteractive(Scanner scanner) {
    System.out.print("Enter text: ");
    if (!scanner.hasNextLine()) {
      return;
    }
    String text = scanner.nextLine();
    System.out.println(
        "Palindromic words count: " + PalindromeChecker.countPalindromicWords(text));
  }

  private static void runBatch(Path filePath, boolean strict) {
    try {
      BatchSummary summary = PalindromeChecker.batchCheck(filePath, strict);
      for (BatchSummary.LineOutcome row : summary.outcomes()) {
        System.out.printf(
            "Line %d [%s] \"%s\" -> cleaned=\"%s\" (%s)%n",
            row.lineNumber(),
            row.result().palindrome() ? "PASS" : "FAIL",
            row.original(),
            row.result().cleaned(),
            row.result().message());
      }
      System.out.printf(
          "Summary: total=%d, palindromes=%d, non-palindromes=%d%n",
          summary.totalLines(), summary.palindromeCount(), summary.nonPalindromeCount());
    } catch (IOException ex) {
      LOGGER.log(System.Logger.Level.ERROR, "Batch check failed", ex);
      System.err.println("Could not read file: " + ex.getMessage());
      System.exit(1);
    }
  }

  private static void printMenu() {
    System.out.println("\n=== Palindrome Word Checker ===");
    System.out.println("1. Check phrase (relaxed)   2. Check phrase (strict)");
    System.out.println("3. Longest substring        4. Count palindromic words");
    System.out.println("5. Batch check file         6. Exit");
    System.out.print("Choose option: ");
  }
}
