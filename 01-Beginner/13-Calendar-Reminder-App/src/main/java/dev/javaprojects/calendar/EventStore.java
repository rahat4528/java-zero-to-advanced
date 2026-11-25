package dev.javaprojects.calendar;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * CSV-backed reminder store supporting sorted listing, date queries, 7-day lookahead, and search.
 */
public final class EventStore {
  private static final String HEADER = "id,date,time,title,note";
  private static final Comparator<CalendarEvent> CHRONO_ORDER =
      Comparator.comparing(CalendarEvent::date)
          .thenComparing(
              CalendarEvent::time, Comparator.nullsFirst(LocalTime::compareTo))
          .thenComparingLong(CalendarEvent::id);

  private final Path csvPath;
  private final Map<Long, CalendarEvent> events = new LinkedHashMap<>();
  private long nextId = 1L;

  /** Creates an event store backed by {@code csvPath} and loads persisted events if present. */
  public EventStore(Path csvPath) throws IOException {
    this.csvPath = Objects.requireNonNull(csvPath, "csvPath must not be null");
    load();
  }

  /** Reloads all events from disk. Missing file results in an empty store. */
  public void load() throws IOException {
    events.clear();
    if (!Files.exists(csvPath)) {
      nextId = 1L;
      return;
    }
    List<String> lines = Files.readAllLines(csvPath, StandardCharsets.UTF_8);
    long maxId = 0L;
    for (int i = 0; i < lines.size(); i++) {
      String trimmed = lines.get(i).trim();
      if (trimmed.isEmpty() || (i == 0 && trimmed.equalsIgnoreCase(HEADER))) {
        continue;
      }
      List<String> cols = decodeCsvRow(trimmed);
      if (cols.size() != 5) {
        throw new CalendarEventException("Corrupt CSV row at line " + (i + 1));
      }
      long id = Long.parseLong(cols.get(0));
      LocalDate date = EventParser.parseDate(cols.get(1));
      LocalTime time = EventParser.parseOptionalTime(cols.get(2));
      CalendarEvent ev = new CalendarEvent(id, date, time, cols.get(3), cols.get(4));
      events.put(id, ev);
      maxId = Math.max(maxId, id);
    }
    nextId = maxId + 1L;
  }

  /** Adds an event and persists the store to disk. */
  public CalendarEvent add(LocalDate date, LocalTime time, String title, String note)
      throws IOException {
    CalendarEvent event = new CalendarEvent(nextId++, date, time, title, note);
    events.put(event.id(), event);
    save();
    return event;
  }

  /** Deletes an event by ID and persists if removed. */
  public boolean delete(long id) throws IOException {
    CalendarEvent removed = events.remove(id);
    if (removed == null) {
      return false;
    }
    save();
    return true;
  }

  /** Returns all events sorted by date then time. */
  public List<CalendarEvent> listAllSorted() {
    List<CalendarEvent> list = new ArrayList<>(events.values());
    list.sort(CHRONO_ORDER);
    return List.copyOf(list);
  }

  /** Returns events scheduled on {@code date}, sorted by time. */
  public List<CalendarEvent> eventsOn(LocalDate date) {
    Objects.requireNonNull(date, "date must not be null");
    List<CalendarEvent> result = new ArrayList<>();
    for (CalendarEvent ev : listAllSorted()) {
      if (ev.date().equals(date)) {
        result.add(ev);
      }
    }
    return List.copyOf(result);
  }

  /** Returns events occurring from {@code fromDate} through {@code fromDate + 7 days} inclusive. */
  public List<CalendarEvent> upcomingSevenDays(LocalDate fromDate) {
    Objects.requireNonNull(fromDate, "fromDate must not be null");
    LocalDate end = fromDate.plusDays(7);
    List<CalendarEvent> result = new ArrayList<>();
    for (CalendarEvent ev : listAllSorted()) {
      if (!ev.date().isBefore(fromDate) && !ev.date().isAfter(end)) {
        result.add(ev);
      }
    }
    return List.copyOf(result);
  }

  /** Searches title and note case-insensitively. */
  public List<CalendarEvent> search(String query) {
    Objects.requireNonNull(query, "query must not be null");
    String needle = query.trim().toLowerCase(Locale.ROOT);
    if (needle.isEmpty()) {
      return listAllSorted();
    }
    List<CalendarEvent> result = new ArrayList<>();
    for (CalendarEvent ev : listAllSorted()) {
      if (ev.title().toLowerCase(Locale.ROOT).contains(needle)
          || ev.note().toLowerCase(Locale.ROOT).contains(needle)) {
        result.add(ev);
      }
    }
    return List.copyOf(result);
  }

  /** Returns the set of dates that have at least one scheduled event. */
  public Set<LocalDate> eventDates() {
    Set<LocalDate> dates = new HashSet<>();
    for (CalendarEvent ev : events.values()) {
      dates.add(ev.date());
    }
    return Set.copyOf(dates);
  }

  private void save() throws IOException {
    Path parent = csvPath.toAbsolutePath().getParent();
    if (parent != null) {
      Files.createDirectories(parent);
    }
    List<String> lines = new ArrayList<>(events.size() + 1);
    lines.add(HEADER);
    for (CalendarEvent ev : listAllSorted()) {
      lines.add(
          encodeCsvRow(
              List.of(
                  Long.toString(ev.id()),
                  ev.date().toString(),
                  ev.time() == null ? "" : ev.time().toString(),
                  ev.title(),
                  ev.note())));
    }
    Files.write(csvPath, lines, StandardCharsets.UTF_8);
  }

  private static String encodeCsvRow(List<String> fields) {
    StringBuilder sb = new StringBuilder();
    for (int i = 0; i < fields.size(); i++) {
      if (i > 0) {
        sb.append(',');
      }
      String val = fields.get(i).replace("\r", " ").replace("\n", " ");
      boolean quote = val.indexOf(',') >= 0 || val.indexOf('"') >= 0;
      if (!quote) {
        sb.append(val);
      } else {
        sb.append('"');
        for (int j = 0; j < val.length(); j++) {
          char ch = val.charAt(j);
          if (ch == '"') {
            sb.append("\"\"");
          } else {
            sb.append(ch);
          }
        }
        sb.append('"');
      }
    }
    return sb.toString();
  }

  private static List<String> decodeCsvRow(String line) {
    List<String> fields = new ArrayList<>();
    StringBuilder current = new StringBuilder();
    boolean inQuotes = false;
    int i = 0;
    while (i < line.length()) {
      char ch = line.charAt(i);
      if (inQuotes) {
        if (ch == '"') {
          if (i + 1 < line.length() && line.charAt(i + 1) == '"') {
            current.append('"');
            i += 2;
            continue;
          }
          inQuotes = false;
          i++;
        } else {
          current.append(ch);
          i++;
        }
      } else if (ch == '"' && current.isEmpty()) {
        inQuotes = true;
        i++;
      } else if (ch == ',') {
        fields.add(current.toString());
        current.setLength(0);
        i++;
      } else {
        current.append(ch);
        i++;
      }
    }
    fields.add(current.toString());
    return fields;
  }
}
