package dev.javaprojects.library;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Scanner;

/** Console menu CLI for managing library books, members, loans, returns, and overdue fines. */
public final class Main {
  private static final System.Logger LOGGER = System.getLogger(Main.class.getName());

  private Main() {}

  /** Runs the library CLI against the current working directory (or {@code args[0]}). */
  public static void main(String[] args) {
    Path dataDir = Path.of(args.length > 0 ? args[0] : ".");
    Library library;
    try {
      library = new Library(dataDir, Clock.systemDefaultZone());
    } catch (IOException | LibraryException ex) {
      LOGGER.log(System.Logger.Level.ERROR, "Failed to load library data", ex);
      System.err.println("Startup error: " + ex.getMessage());
      System.exit(1);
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
          case "1" -> addBook(scanner, library);
          case "2" -> registerMember(scanner, library);
          case "3" -> issueBook(scanner, library);
          case "4" -> returnBook(scanner, library);
          case "5" -> searchBooks(scanner, library);
          case "6" -> printLoans("Overdue Loans", library.overdueLoans());
          case "7" -> listMemberLoans(scanner, library);
          case "8" -> printBooks(library.allBooks());
          case "9", "q", "Q" -> running = false;
          default -> System.out.println("Unknown option. Choose 1-9.");
        }
      }
      System.out.println("Goodbye.");
    }
  }

  private static void addBook(Scanner scanner, Library library) {
    String title = readLine(scanner, "Title: ");
    String author = readLine(scanner, "Author: ");
    String isbn = readLine(scanner, "ISBN-10 or ISBN-13: ");
    String copiesRaw = readLine(scanner, "Total copies: ");
    try {
      int copies = Integer.parseInt(copiesRaw);
      Book added = library.addBook(title, author, isbn, copies);
      System.out.println("Added Book #" + added.id() + ": " + added.title());
    } catch (NumberFormatException ex) {
      System.out.println("Copies must be a valid integer.");
    } catch (LibraryException | IOException ex) {
      System.out.println("Error: " + ex.getMessage());
    }
  }

  private static void registerMember(Scanner scanner, Library library) {
    String name = readLine(scanner, "Member name: ");
    try {
      Member m = library.registerMember(name);
      System.out.println("Registered Member #" + m.id() + ": " + m.name());
    } catch (LibraryException | IOException ex) {
      System.out.println("Error: " + ex.getMessage());
    }
  }

  private static void issueBook(Scanner scanner, Library library) {
    try {
      long bookId = Long.parseLong(readLine(scanner, "Book ID: "));
      long memberId = Long.parseLong(readLine(scanner, "Member ID: "));
      Loan loan = library.issueBook(bookId, memberId);
      System.out.println(
          "Issued Loan #" + loan.id() + " | Due date: " + loan.dueDate());
    } catch (NumberFormatException ex) {
      System.out.println("IDs must be numeric.");
    } catch (LibraryException | IOException ex) {
      System.out.println("Blocked: " + ex.getMessage());
    }
  }

  private static void returnBook(Scanner scanner, Library library) {
    try {
      long loanId = Long.parseLong(readLine(scanner, "Loan ID: "));
      Loan returned = library.returnBook(loanId);
      System.out.println(
          "Returned Loan #" + returned.id() + " | Late fine: " + returned.fineUnits());
    } catch (NumberFormatException ex) {
      System.out.println("Loan ID must be numeric.");
    } catch (LibraryException | IOException ex) {
      System.out.println("Error: " + ex.getMessage());
    }
  }

  private static void searchBooks(Scanner scanner, Library library) {
    String query = readLine(scanner, "Search (title/author/ISBN): ");
    printBooks(library.searchBooks(query));
  }

  private static void listMemberLoans(Scanner scanner, Library library) {
    try {
      long memberId = Long.parseLong(readLine(scanner, "Member ID: "));
      printLoans("Loans for Member #" + memberId, library.memberLoans(memberId));
    } catch (NumberFormatException ex) {
      System.out.println("Member ID must be numeric.");
    } catch (LibraryException ex) {
      System.out.println("Error: " + ex.getMessage());
    }
  }

  private static void printBooks(List<Book> list) {
    if (list.isEmpty()) {
      System.out.println("No books found.");
      return;
    }
    System.out.printf(
        "%-4s %-28s %-20s %-14s %s%n", "ID", "Title", "Author", "ISBN", "Avail/Total");
    System.out.println("-".repeat(82));
    for (Book b : list) {
      System.out.printf(
          "%-4d %-28s %-20s %-14s %d/%d%n",
          b.id(), b.title(), b.author(), b.isbn(), b.availableCopies(), b.totalCopies());
    }
  }

  private static void printLoans(String heading, List<Loan> list) {
    System.out.println("--- " + heading + " ---");
    if (list.isEmpty()) {
      System.out.println("None.");
      return;
    }
    for (Loan l : list) {
      String status =
          l.isActive() ? "ACTIVE (due " + l.dueDate() + ")" : "RETURNED (" + l.returnDate() + ")";
      System.out.printf(
          "Loan #%d | Book #%d | Member #%d | Issued %s | %s | Fine: %d%n",
          l.id(), l.bookId(), l.memberId(), l.issueDate(), status, l.fineUnits());
    }
  }

  private static String readLine(Scanner scanner, String prompt) {
    System.out.print(prompt);
    return scanner.hasNextLine() ? scanner.nextLine().trim() : "";
  }

  private static void printMenu() {
    System.out.println("\n=== Library Manager CLI ===");
    System.out.println("1. Add book          2. Register member   3. Issue book");
    System.out.println("4. Return book       5. Search books      6. Overdue loans");
    System.out.println("7. Member loans      8. List all books    9. Exit");
    System.out.print("Choose option: ");
  }
}
