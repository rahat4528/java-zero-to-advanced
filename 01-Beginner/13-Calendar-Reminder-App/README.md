# 13-Calendar-Reminder-App

A Java 21 console calendar and reminder manager displaying Monday- or Sunday-first month grids with optional ANSI highlights and persisting sorted events to CSV.

---

## 1. Overview
**13-Calendar-Reminder-App** renders calendar month grids via `YearMonth` and `LocalDate`, highlights today (`ANSI` colors or `--no-color` brackets) and event dates, navigates across month and year boundaries, and stores reminders (`id`, `date`, optional `time`, `title`, `note`) in `events.csv`.

---

## 2. Problem Statement
Hand-rolled calendar grid calculations frequently miscompute leap years (such as `1900` vs `2000` vs `2024`), fail to reject invalid dates (`2023-02-29`), or break month navigation across December/January.

---

## 3. Objectives
- Render clean month grids starting on Monday or Sunday with optional `--no-color` mode.
- Validate dates strictly (`ResolverStyle.STRICT`), rejecting `2023-02-29` while supporting `2024-02-29`.
- Sort events chronologically by date then time (all-day events first).
- Support adding, deleting, listing all, filtering by date, 7-day upcoming lookahead, and keyword search.

---

## 4. Features
- **Pure `CalendarRenderer`**: Produces deterministic formatted calendar grid strings with today and event markers.
- **Strict `EventParser`**: Uses `uuuu-MM-dd` and `HH:mm` with `ResolverStyle.STRICT`.
- **CSV Persistence (`EventStore`)**: Saves and reloads reminders with RFC-4180 CSV quoting.

---

## 5. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — `CalendarEvent` record, `switch` expressions.
- **Core APIs**: `java.time.YearMonth`, `java.time.LocalDate`, `java.time.DayOfWeek`, `java.time.LocalTime`, `java.nio.file.Files` — standard JDK only.
- **Testing & Quality**: JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google-style Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Database Required**: No (local `events.csv`).
- **Internet / External Service Required**: No.

---

## 6. Folder Structure
```text
13-Calendar-Reminder-App/
├── config/checkstyle.xml
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/java/dev/javaprojects/calendar/
    │   ├── CalendarEvent.java
    │   ├── CalendarEventException.java
    │   ├── CalendarRenderer.java
    │   ├── EventParser.java
    │   ├── EventStore.java
    │   └── Main.java
    └── test/java/dev/javaprojects/calendar/
        └── CalendarReminderTest.java
```

---

## 7. Prerequisites
- **JDK 21+** (`java` and `javac`)
- Write permission in the working directory (or custom `--file <path>`)

---

## 8. Build and Run

### Windows (PowerShell / CMD)
```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp clean verify -Pquality
java -jar target\calendar-reminder-app-1.0.0.jar
java -jar target\calendar-reminder-app-1.0.0.jar --no-color --sunday
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/calendar-reminder-app-1.0.0.jar
```

---

## 9. Testing Instructions
```bash
./mvnw -B -ntp clean verify
```
JaCoCo coverage across non-`Main` classes: `175/216` lines (`81.0%`).

---

## 10. Demo Evidence
Captured from running `java -jar target\calendar-reminder-app-1.0.0.jar --no-color --sunday`:

```text
       February 2024
Su  Mo  Tu  We  Th  Fr  Sa
                 1   2   3
 4   5   6   7   8   9  10
11  12  13  14  15  16  17
18  19  20  21  22  23  24
25  26  27  28  29*
1.Prev month  2.Next month  3.Jump month  4.Toggle start (Sun)
5.Add event   6.List all    7.By date     8.Upcoming 7d  9.Search  10.Delete  0.Exit
Choose option: --- All Events ---
  #1 | 2024-02-29 10:30   | Leap Day Review (Quarterly checkpoint)
```

---

## 11. Known Limitations
- Multi-day recurring events (for example weekly/monthly repeats) are not modeled; each reminder corresponds to one specific calendar date.

---

## 12. Testing Status
- **Built**: Yes (`maven.compiler.release=21` compiled with `JBR-25.0.2`, `-Xlint:all -Werror`, zero warnings; Checkstyle + SpotBugs `-Pquality` passed with 0 findings).
- **Run**: Yes (interactive month navigation, Feb 2024 leap-day grid, event add, and listing verified).
- **Tested**: 3 / 3 JUnit 5 tests passed (0 failed, 0 skipped).
- **Unverified**: None.
