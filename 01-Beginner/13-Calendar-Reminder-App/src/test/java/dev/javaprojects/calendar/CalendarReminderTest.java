package dev.javaprojects.calendar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CalendarReminderTest {
  @Test
  void checksWeekdaysLeapYearsAndInvalidDates() {
    assertEquals(DayOfWeek.SATURDAY, LocalDate.of(2000, 1, 1).getDayOfWeek());
    assertEquals(DayOfWeek.THURSDAY, LocalDate.of(2024, 2, 29).getDayOfWeek());

    assertFalse(EventParser.isLeapYear(1900));
    assertTrue(EventParser.isLeapYear(2000));
    assertTrue(EventParser.isLeapYear(2024));

    assertThrows(CalendarEventException.class, () -> EventParser.parseDate("2023-02-29"));
    assertEquals(LocalDate.of(2024, 2, 29), EventParser.parseDate("2024-02-29"));
  }

  @Test
  void matchesSnapshotOfFeb2024GridAndMonthNavigationAcrossYearBoundary() {
    String grid =
        CalendarRenderer.renderMonth(
            YearMonth.of(2024, 2), LocalDate.of(2024, 2, 29), false, false, Set.of());

    String expected =
        "       February 2024\n"
            + "Su  Mo  Tu  We  Th  Fr  Sa\n"
            + "                 1   2   3 \n"
            + " 4   5   6   7   8   9  10 \n"
            + "11  12  13  14  15  16  17 \n"
            + "18  19  20  21  22  23  24 \n"
            + "25  26  27  28  [29]\n";
    assertEquals(expected, grid);

    assertEquals(YearMonth.of(2025, 1), CalendarRenderer.nextMonth(YearMonth.of(2024, 12)));
    assertEquals(YearMonth.of(2023, 12), CalendarRenderer.previousMonth(YearMonth.of(2024, 1)));
  }

  @Test
  void sortsEventsByDateAndTimeAndSupportsQueriesAndPersistence(@TempDir Path dir)
      throws IOException {
    Path csv = dir.resolve("events.csv");
    EventStore store = new EventStore(csv);
    store.add(LocalDate.of(2026, 3, 5), LocalTime.of(14, 0), "Demo", "Client review");
    store.add(LocalDate.of(2026, 3, 1), LocalTime.of(16, 30), "Afternoon Standup", "");
    store.add(LocalDate.of(2026, 3, 1), null, "All-Day Kickoff", "");
    store.add(LocalDate.of(2026, 3, 1), LocalTime.of(9, 0), "Morning Sync", "Room B");
    store.add(LocalDate.of(2026, 3, 20), LocalTime.of(10, 0), "Later Milestone", "");

    EventStore reloaded = new EventStore(csv);
    List<CalendarEvent> all = reloaded.listAllSorted();
    assertEquals(5, all.size());
    assertEquals("All-Day Kickoff", all.get(0).title());
    assertEquals("Morning Sync", all.get(1).title());
    assertEquals("Afternoon Standup", all.get(2).title());
    assertEquals("Demo", all.get(3).title());

    assertEquals(3, reloaded.eventsOn(LocalDate.of(2026, 3, 1)).size());
    assertEquals(4, reloaded.upcomingSevenDays(LocalDate.of(2026, 3, 1)).size());
    assertEquals(1, reloaded.search("room b").size());

    assertTrue(reloaded.delete(all.get(1).id()));
    assertEquals(4, reloaded.listAllSorted().size());
  }
}
