package dev.javaprojects.calendar;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Scanner;

/** Console CLI for rendering month grids and managing persisted reminder events. */
public final class Main {
  private static final System.Logger LOGGER = System.getLogger(Main.class.getName());

  private Main() {}

  /** Entry point supporting {@code --no-color}, {@code --sunday}, and {@code --file <path>}. */
  public static void main(String[] args) {
    boolean useColor = true;
    boolean mondayStart = true;
    Path eventsPath = Path.of("events.csv");

    for (int i = 0; i < args.length; i++) {
      switch (args[i]) {
        case "--no-color" -> useColor = false;
        case "--sunday" -> mondayStart = false;
        case "--monday" -> mondayStart = true;
        case "--file" -> {
          if (i + 1 >= args.length) {
            System.err.println("Missing path after --file");
            System.exit(1);
            return;
          }
          eventsPath = Path.of(args[++i]);
        }
        default -> {
          System.err.println("Unknown option: " + args[i]);
          System.exit(1);
          return;
        }
      }
    }

    Clock clock = Clock.systemDefaultZone();
    EventStore store;
    try {
      store = new EventStore(eventsPath);
    } catch (IOException | CalendarEventException ex) {
      LOGGER.log(System.Logger.Level.ERROR, "Failed to load events", ex);
      System.err.println("Startup error: " + ex.getMessage());
      System.exit(1);
      return;
    }

    LocalDate today = LocalDate.now(clock);
    YearMonth viewing = YearMonth.from(today);

    try (Scanner scanner = new Scanner(System.in, StandardCharsets.UTF_8)) {
      boolean running = true;
      while (running) {
        System.out.println();
        System.out.print(
            CalendarRenderer.renderMonth(
                viewing, today, mondayStart, useColor, store.eventDates()));
        printMenu(mondayStart);
        if (!scanner.hasNextLine()) {
          break;
        }
        String choice = scanner.nextLine().trim();
        switch (choice) {
          case "1" -> viewing = CalendarRenderer.previousMonth(viewing);
          case "2" -> viewing = CalendarRenderer.nextMonth(viewing);
          case "3" -> {
            System.out.print("Month (yyyy-MM): ");
            if (scanner.hasNextLine()) {
              try {
                viewing = EventParser.parseYearMonth(scanner.nextLine());
              } catch (CalendarEventException ex) {
                System.out.println(ex.getMessage());
              }
            }
          }
          case "4" -> mondayStart = !mondayStart;
          case "5" -> addEvent(scanner, store);
          case "6" -> printEvents("All Events", store.listAllSorted());
          case "7" -> eventsOnDate(scanner, store);
          case "8" -> printEvents("Upcoming 7 Days", store.upcomingSevenDays(today));
          case "9" -> searchEvents(scanner, store);
          case "10" -> deleteEvent(scanner, store);
          case "0", "q", "Q" -> running = false;
          default -> System.out.println("Unknown option.");
        }
      }
      System.out.println("Goodbye.");
    }
  }

  private static void addEvent(Scanner scanner, EventStore store) {
    try {
      LocalDate date = EventParser.parseDate(readLine(scanner, "Date (yyyy-MM-dd): "));
      LocalTime time =
          EventParser.parseOptionalTime(readLine(scanner, "Time (HH:mm, blank for all-day): "));
      String title = readLine(scanner, "Title: ");
      String note = readLine(scanner, "Note (optional): ");
      CalendarEvent added = store.add(date, time, title, note);
      System.out.println("Added: " + added.formatLine());
    } catch (CalendarEventException | IOException ex) {
      System.out.println("Error: " + ex.getMessage());
    }
  }

  private static void eventsOnDate(Scanner scanner, EventStore store) {
    try {
      LocalDate date = EventParser.parseDate(readLine(scanner, "Date (yyyy-MM-dd): "));
      printEvents("Events on " + date, store.eventsOn(date));
    } catch (CalendarEventException ex) {
      System.out.println("Error: " + ex.getMessage());
    }
  }

  private static void searchEvents(Scanner scanner, EventStore store) {
    String query = readLine(scanner, "Search keyword: ");
    printEvents("Search results", store.search(query));
  }

  private static void deleteEvent(Scanner scanner, EventStore store) {
    String raw = readLine(scanner, "Event ID to delete: ");
    try {
      long id = Long.parseLong(raw);
      if (store.delete(id)) {
        System.out.println("Deleted event #" + id);
      } else {
        System.out.println("No event found with ID #" + id);
      }
    } catch (NumberFormatException ex) {
      System.out.println("Invalid numeric ID.");
    } catch (IOException ex) {
      System.out.println("Failed to update file: " + ex.getMessage());
    }
  }

  private static void printEvents(String heading, List<CalendarEvent> list) {
    System.out.println("--- " + heading + " ---");
    if (list.isEmpty()) {
      System.out.println("No events.");
      return;
    }
    for (CalendarEvent ev : list) {
      System.out.println("  " + ev.formatLine());
    }
  }

  private static String readLine(Scanner scanner, String prompt) {
    System.out.print(prompt);
    return scanner.hasNextLine() ? scanner.nextLine().trim() : "";
  }

  private static void printMenu(boolean mondayStart) {
    System.out.println(
        "1.Prev month  2.Next month  3.Jump month  4.Toggle start ("
            + (mondayStart ? "Mon" : "Sun")
            + ")");
    System.out.println(
        "5.Add event   6.List all    7.By date     8.Upcoming 7d  9.Search  10.Delete  0.Exit");
    System.out.print("Choose option: ");
  }
}
