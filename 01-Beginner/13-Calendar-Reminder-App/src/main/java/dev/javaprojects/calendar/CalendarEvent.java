package dev.javaprojects.calendar;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Objects;

/** Immutable reminder event scheduled on a calendar date with optional time and note. */
public record CalendarEvent(
    long id, LocalDate date, LocalTime time, String title, String note) {
  /** Validates required event fields and normalizes optional fields. */
  public CalendarEvent {
    if (id <= 0) {
      throw new CalendarEventException("Event ID must be positive");
    }
    Objects.requireNonNull(date, "date must not be null");
    Objects.requireNonNull(title, "title must not be null");
    title = title.trim();
    if (title.isEmpty()) {
      throw new CalendarEventException("Event title cannot be blank");
    }
    note = Objects.requireNonNullElse(note, "").trim();
  }

  /** Formats the event for single-line listing. */
  public String formatLine() {
    String timePart = time == null ? "ALL-DAY" : time.toString();
    String notePart = note.isEmpty() ? "" : " (" + note + ")";
    return String.format("#%d | %s %-7s | %s%s", id, date, timePart, title, notePart);
  }
}
