package dev.javaprojects.calendar;

/** Domain exception thrown when dates, times, or event records are invalid. */
public class CalendarEventException extends IllegalArgumentException {
  private static final long serialVersionUID = 1L;

  /** Creates a calendar exception with an explanatory error message. */
  public CalendarEventException(String message) {
    super(message);
  }
}
