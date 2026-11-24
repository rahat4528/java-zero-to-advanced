package dev.javaprojects.unitconverter;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Scanner;

/** Console menu CLI for converting units and inspecting the last 10 conversions. */
public final class Main {
  private Main() {}

  /** Launches the interactive unit converter menu. */
  public static void main(String[] args) {
    Converter converter = new Converter();
    History history = new History();
    try (Scanner scanner = new Scanner(System.in, StandardCharsets.UTF_8)) {
      while (true) {
        printMenu();
        if (!scanner.hasNextLine()) {
          break;
        }
        String choice = scanner.nextLine().trim();
        if ("q".equalsIgnoreCase(choice) || "0".equals(choice)) {
          System.out.println("Goodbye.");
          break;
        }
        if ("h".equalsIgnoreCase(choice)) {
          printHistory(history);
          continue;
        }
        UnitCategory category = parseCategory(choice);
        if (category == null) {
          System.out.println("Invalid option. Choose 1-6, 'h' for history, or 'q' to quit.");
          continue;
        }
        runConversionPrompt(scanner, converter, history, category);
      }
    }
  }

  private static void runConversionPrompt(
      Scanner scanner, Converter converter, History history, UnitCategory category) {
    System.out.println("Available units: " + String.join(", ", converter.canonicalUnits(category)));
    System.out.print("From unit: ");
    if (!scanner.hasNextLine()) {
      return;
    }
    final String fromUnit = scanner.nextLine().trim();
    System.out.print("To unit: ");
    if (!scanner.hasNextLine()) {
      return;
    }
    String toUnit = scanner.nextLine().trim();
    System.out.print("Value: ");
    if (!scanner.hasNextLine()) {
      return;
    }
    String rawValue = scanner.nextLine().trim();
    try {
      BigDecimal input = new BigDecimal(rawValue);
      ConversionRecord result = converter.convert(category, fromUnit, toUnit, input);
      history.record(result);
      System.out.println("Result: " + result.summaryLine());
    } catch (NumberFormatException ex) {
      System.out.println("Invalid numeric value: '" + rawValue + "'");
    } catch (UnitConversionException ex) {
      System.out.println("Conversion error: " + ex.getMessage());
    }
  }

  private static void printHistory(History history) {
    List<ConversionRecord> items = history.entries();
    if (items.isEmpty()) {
      System.out.println("No conversions recorded yet.");
      return;
    }
    System.out.println("--- Last " + items.size() + " Conversion(s) ---");
    for (int i = 0; i < items.size(); i++) {
      System.out.printf("%2d. %s%n", i + 1, items.get(i).summaryLine());
    }
  }

  private static UnitCategory parseCategory(String input) {
    return switch (input) {
      case "1" -> UnitCategory.LENGTH;
      case "2" -> UnitCategory.MASS;
      case "3" -> UnitCategory.TEMPERATURE;
      case "4" -> UnitCategory.VOLUME;
      case "5" -> UnitCategory.SPEED;
      case "6" -> UnitCategory.DATA_SIZE;
      default -> null;
    };
  }

  private static void printMenu() {
    System.out.println("\n=== Unit Converter ===");
    System.out.println("1. Length      2. Mass        3. Temperature");
    System.out.println("4. Volume      5. Speed       6. Data Size (1024-based)");
    System.out.println("h. History (last 10)          q. Quit");
    System.out.print("Choose option: ");
  }
}
