package dev.javaprojects.splitexpense;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Scanner;

/** CLI entry point for {@code 12-Split-Expense-App} with interactive ledger or {@code --demo}. */
public final class Main {
  private Main() {}

  /** Runs scripted 4-person {@code --demo} or interactive SQLite ledger menu. */
  public static void main(String[] args) {
    boolean demo = false;
    Path dbPath = Path.of("split_expenses.db");

    for (int i = 0; i < args.length; i++) {
      switch (args[i]) {
        case "--demo" -> demo = true;
        case "--db" -> {
          if (i + 1 >= args.length) {
            System.err.println("Missing file path after --db");
            System.exit(1);
            return;
          }
          dbPath = Path.of(args[++i]);
        }
        case "--help", "-h" -> {
          System.out.println("Usage: split-expense [--db split_expenses.db] [--demo]");
          return;
        }
        default -> {
          System.err.println("Unknown option: " + args[i]);
          System.exit(1);
          return;
        }
      }
    }

    if (demo) {
      runDemo();
      return;
    }

    try (Database db = Database.openFile(dbPath);
        Scanner scanner = new Scanner(System.in, StandardCharsets.UTF_8)) {
      LedgerService ledger = new LedgerService(db);
      runMenu(ledger, scanner);
    } catch (SplitExpenseException ex) {
      System.err.println("Ledger error: " + ex.getMessage());
      System.exit(1);
    }
  }

  private static void runMenu(LedgerService ledger, Scanner scanner) {
    System.out.println("=== Split Expense CLI ===");
    while (true) {
      System.out.println(
          "1. Create Group 2. Add Expense 3. Settle Plan 4. Record Settlement 0. Exit");
      System.out.print("Option: ");
      if (!scanner.hasNextLine()) {
        break;
      }
      String choice = scanner.nextLine().trim();
      try {
        switch (choice) {
          case "1" -> {
            System.out.print("Group name: ");
            String groupName = scanner.nextLine().trim();
            System.out.print("Members (comma-separated): ");
            List<String> names =
                Arrays.stream(scanner.nextLine().split(",")).map(String::trim).toList();
            List<Member> created = ledger.createGroup(groupName, names);
            System.out.println("Created group #" + created.get(0).groupId() + " -> " + created);
          }
          case "2" -> {
            System.out.print("Group ID: ");
            long gid = Long.parseLong(scanner.nextLine().trim());
            System.out.print("Payer Member ID: ");
            long pid = Long.parseLong(scanner.nextLine().trim());
            System.out.print("Description: ");
            String desc = scanner.nextLine().trim();
            System.out.print("Amount ($ decimal): ");
            long cents = Money.parsePositive(scanner.nextLine()).cents();
            List<Long> allIds = ledger.listMembers(gid).stream().map(Member::id).toList();
            Expense exp =
                ledger.addExpense(
                    gid, pid, desc, LocalDate.now(), cents, new SplitStrategy.Equal(allIds));
            System.out.println("Saved expense #" + exp.id());
          }
          case "3" -> {
            System.out.print("Group ID: ");
            long gid = Long.parseLong(scanner.nextLine().trim());
            System.out.println(ledger.exportMarkdownSummary(gid));
          }
          case "4" -> {
            System.out.print("Group ID: ");
            final long gid = Long.parseLong(scanner.nextLine().trim());
            System.out.print("From Member ID: ");
            long from = Long.parseLong(scanner.nextLine().trim());
            System.out.print("To Member ID: ");
            long to = Long.parseLong(scanner.nextLine().trim());
            System.out.print("Amount ($ decimal): ");
            long cents = Money.parsePositive(scanner.nextLine()).cents();
            ledger.recordSettlement(gid, from, to, cents, LocalDate.now());
            System.out.println("Recorded settlement.");
          }
          case "0" -> {
            System.out.println("Goodbye.");
            return;
          }
          default -> System.out.println("Unknown option: " + choice);
        }
      } catch (NumberFormatException | SplitExpenseException ex) {
        System.out.println("Error: " + ex.getMessage());
      }
    }
  }

  private static void runDemo() {
    try (Database db = Database.openInMemory()) {
      LedgerService ledger = new LedgerService(db);
      List<Member> members =
          ledger.createGroup("Road Trip", List.of("Alice", "Bob", "Carol", "Dave"));
      long gid = members.get(0).groupId();
      long alice = members.get(0).id();
      long bob = members.get(1).id();
      long carol = members.get(2).id();
      long dave = members.get(3).id();

      ledger.addExpense(
          gid,
          alice,
          "Cabin Lodging",
          LocalDate.of(2026, 7, 10),
          12000L,
          new SplitStrategy.Equal(List.of(alice, bob, carol, dave)));

      Map<Long, BigDecimal> fuelPct = new LinkedHashMap<>();
      fuelPct.put(bob, new BigDecimal("50"));
      fuelPct.put(carol, new BigDecimal("25"));
      fuelPct.put(dave, new BigDecimal("25"));
      ledger.addExpense(
          gid,
          bob,
          "Highway Fuel",
          LocalDate.of(2026, 7, 11),
          4000L,
          new SplitStrategy.Percent(fuelPct));

      System.out.print(ledger.exportMarkdownSummary(gid));
      System.out.println("CSV Export:\n" + ledger.exportCsvSummary(gid));
    }
  }
}
