package dev.javaprojects.billsplitter;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;

/** Console CLI for equal, weighted, and itemized bill splitting with tax and tip. */
public final class Main {
  private Main() {}

  /** Launches the interactive bill splitter. */
  public static void main(String[] args) {
    try (Scanner scanner = new Scanner(System.in, StandardCharsets.UTF_8)) {
      System.out.println("=== Bill Splitter ===");
      int peopleCount = readPeopleCount(scanner);
      List<String> names = new ArrayList<>(peopleCount);
      for (int i = 1; i <= peopleCount; i++) {
        names.add(readOptionalName(scanner, i));
      }

      BigDecimal taxPct = readPercent(scanner, "Tax % (0-100): ", "Tax");
      BigDecimal tipPct = readPercent(scanner, "Tip % (0-100): ", "Tip");

      System.out.println("Split mode: 1) Equal  2) Weighted shares  3) Itemized");
      String mode = readLine(scanner, "Choose mode (1-3): ");

      Bill.SplitReport report =
          switch (mode) {
            case "1" -> {
              Money subtotal = readMoney(scanner, "Subtotal (e.g. 100.00): ");
              yield Bill.evaluateEqual(subtotal, taxPct, tipPct, names);
            }
            case "2" -> {
              Money subtotal = readMoney(scanner, "Subtotal (e.g. 100.00): ");
              List<BigDecimal> weights = new ArrayList<>(peopleCount);
              for (String name : names) {
                weights.add(readPositiveWeight(scanner, "Weight for " + name + ": "));
              }
              yield Bill.evaluateWeighted(subtotal, taxPct, tipPct, names, weights);
            }
            case "3" -> {
              List<BillItem> items = readItems(scanner, names);
              yield Bill.evaluateItemized(names, items, taxPct, tipPct);
            }
            default -> throw new BillValidationException("Invalid mode selection: " + mode);
          };

      System.out.println();
      System.out.print(Bill.formatTable(report));
    } catch (BillValidationException ex) {
      System.err.println("Input error: " + ex.getMessage());
      System.exit(1);
    }
  }

  private static int readPeopleCount(Scanner scanner) {
    while (true) {
      String raw = readLine(scanner, "Number of people (1-50): ");
      try {
        int count = Integer.parseInt(raw);
        if (count >= Bill.MIN_PEOPLE && count <= Bill.MAX_PEOPLE) {
          return count;
        }
        System.out.println("People count must be between 1 and 50.");
      } catch (NumberFormatException ex) {
        System.out.println("Enter a valid whole number.");
      }
    }
  }

  private static String readOptionalName(Scanner scanner, int index) {
    String raw = readLine(scanner, "Name for person " + index + " [Person " + index + "]: ");
    return raw.isEmpty() ? "Person " + index : raw;
  }

  private static Money readMoney(Scanner scanner, String prompt) {
    while (true) {
      String raw = readLine(scanner, prompt);
      try {
        return Money.parseNonNegative(raw);
      } catch (BillValidationException ex) {
        System.out.println(ex.getMessage());
      }
    }
  }

  private static BigDecimal readPercent(Scanner scanner, String prompt, String label) {
    while (true) {
      String raw = readLine(scanner, prompt);
      try {
        return Bill.parsePercentage(raw, label);
      } catch (BillValidationException ex) {
        System.out.println(ex.getMessage());
      }
    }
  }

  private static BigDecimal readPositiveWeight(Scanner scanner, String prompt) {
    while (true) {
      String raw = readLine(scanner, prompt);
      try {
        BigDecimal w = new BigDecimal(raw);
        if (w.compareTo(BigDecimal.ZERO) > 0) {
          return w;
        }
        System.out.println("Weight must be greater than zero.");
      } catch (NumberFormatException ex) {
        System.out.println("Invalid numeric weight.");
      }
    }
  }

  private static List<BillItem> readItems(Scanner scanner, List<String> names) {
    int count = Integer.parseInt(readLine(scanner, "Number of items: "));
    if (count <= 0) {
      throw new BillValidationException("Item count must be positive");
    }
    System.out.println("Participant numbers (1-based):");
    for (int i = 0; i < names.size(); i++) {
      System.out.println("  " + (i + 1) + ": " + names.get(i));
    }
    List<BillItem> items = new ArrayList<>(count);
    for (int i = 1; i <= count; i++) {
      String desc = readLine(scanner, "Item " + i + " description: ");
      Money price = readMoney(scanner, "Item " + i + " price: ");
      String rawAssignees =
          readLine(scanner, "Assignees (comma-separated 1-based numbers, e.g. 1,2): ");
      String[] parts = rawAssignees.split(",");
      List<Integer> indices = new ArrayList<>();
      for (String p : parts) {
        int oneBased = Integer.parseInt(p.trim());
        indices.add(oneBased - 1);
      }
      items.add(new BillItem(desc, price, indices));
    }
    return items;
  }

  private static String readLine(Scanner scanner, String prompt) {
    System.out.print(prompt);
    if (!scanner.hasNextLine()) {
      throw new BillValidationException("Unexpected end of input");
    }
    return scanner.nextLine().trim();
  }
}
