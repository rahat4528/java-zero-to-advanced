package dev.javaprojects.bmicalc;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Scanner;

/** Console CLI for metric and imperial BMI calculation with CSV history logging. */
public final class Main {
  private Main() {}

  /** Entry point accepting optional {@code --history <path>}. */
  public static void main(String[] args) {
    Path historyPath = Path.of("bmi_history.csv");
    if (args.length >= 2 && "--history".equals(args[0])) {
      historyPath = Path.of(args[1]);
    }
    BmiHistoryStore store = new BmiHistoryStore(historyPath, Clock.systemUTC());

    try (Scanner scanner = new Scanner(System.in, StandardCharsets.UTF_8)) {
      System.out.println("=== BMI Calculator ===");
      System.out.println(BmiCalculator.DISCLAIMER);
      boolean running = true;
      while (running) {
        System.out.println(
            "\n1. Metric (kg, cm)   2. Imperial (lb, ft + in)   3. View History   4. Exit");
        System.out.print("Choose option: ");
        if (!scanner.hasNextLine()) {
          break;
        }
        String choice = scanner.nextLine().trim();
        switch (choice) {
          case "1" -> runMetric(scanner, store);
          case "2" -> runImperial(scanner, store);
          case "3" -> printHistory(store);
          case "4", "q", "Q" -> running = false;
          default -> System.out.println("Unknown option. Choose 1-4.");
        }
      }
      System.out.println("Goodbye.");
    }
  }

  private static void runMetric(Scanner scanner, BmiHistoryStore store) {
    try {
      int age = Integer.parseInt(readLine(scanner, "Age (years): "));
      double weightKg = Double.parseDouble(readLine(scanner, "Weight (20-500 kg): "));
      double heightCm = Double.parseDouble(readLine(scanner, "Height (100-250 cm): "));
      BmiCalculator.BmiResult res = BmiCalculator.calculateMetric(weightKg, heightCm, age);
      System.out.println();
      System.out.print(res.formatReport());
      store.append(res);
    } catch (NumberFormatException ex) {
      System.out.println("Invalid numeric input.");
    } catch (BmiValidationException | IOException ex) {
      System.out.println("Error: " + ex.getMessage());
    }
  }

  private static void runImperial(Scanner scanner, BmiHistoryStore store) {
    try {
      int age = Integer.parseInt(readLine(scanner, "Age (years): "));
      double pounds = Double.parseDouble(readLine(scanner, "Weight (lb): "));
      int feet = Integer.parseInt(readLine(scanner, "Height (feet): "));
      double inches = Double.parseDouble(readLine(scanner, "Height (inches): "));
      BmiCalculator.BmiResult res = BmiCalculator.calculateImperial(pounds, feet, inches, age);
      System.out.println();
      System.out.print(res.formatReport());
      store.append(res);
    } catch (NumberFormatException ex) {
      System.out.println("Invalid numeric input.");
    } catch (BmiValidationException | IOException ex) {
      System.out.println("Error: " + ex.getMessage());
    }
  }

  private static void printHistory(BmiHistoryStore store) {
    try {
      var lines = store.readLines();
      if (lines.isEmpty()) {
        System.out.println("No history entries yet.");
        return;
      }
      for (String line : lines) {
        System.out.println(line);
      }
    } catch (IOException ex) {
      System.out.println("Failed to read history: " + ex.getMessage());
    }
  }

  private static String readLine(Scanner scanner, String prompt) {
    System.out.print(prompt);
    return scanner.hasNextLine() ? scanner.nextLine().trim() : "";
  }
}
