# 02-Digital-Clock-UI

A Java 21 Swing digital clock application synchronized to whole-second boundaries with time zone switching, 12h/24h formatting, light/dark themes, always-on-top mode, and persisted user settings.

---

## 1. Overview
**02-Digital-Clock-UI** renders a large `HH:MM:SS` readout and full date line (`Weekday, dd Month yyyy`) inside a Swing window whose `javax.swing.Timer` aligns its first delay to the remaining milliseconds until the next full second. Users can toggle 12-hour/24-hour mode, choose among `Local`, `UTC`, and four fixed-offset time zones, switch light/dark themes, and pin the window always-on-top with preferences persisted to a properties file.

---

## 2. Problem Statement
Naive GUI clocks polling every 1000 ms drift noticeably across second boundaries and couple time-formatting logic directly into Swing event listeners, making edge cases like midnight, noon, leap days, and offset conversions difficult to verify automatically.

---

## 3. Objectives
- Align the initial `javax.swing.Timer` delay to `1000 - currentMillis` so ticks land on whole-second boundaries.
- Isolate pure instant formatting (`ClockFormatter`) from Swing UI (`ClockFrame`) and persistence (`Settings`).
- Support `Local`, `UTC`, `UTC-05:00`, `UTC+01:00`, `UTC+06:00`, and `UTC+09:00` zones alongside 12h/24h, light/dark theme, and always-on-top toggles.
- Persist preferences cleanly via an injectable `Path` to a UTF-8 properties file.

---

## 4. Features
- **Second-Boundary Timer Alignment**: Computes remaining milliseconds until the next whole second on startup and tick.
- **12h / 24h Format Toggle**: Accurately distinguishes `12:00:00 AM` (`00:00:00`) and `12:00:00 PM` (`12:00:00`).
- **Multi-Zone Selector**: Supports `Local`, `UTC`, `UTC-05:00`, `UTC+01:00`, `UTC+06:00`, and `UTC+09:00`.
- **Theme & Window Controls**: Live light/dark theme switching and always-on-top toggle.
- **Headless CLI Snapshot Mode**: `--snapshot` prints the formatted clock line without opening a window.

---

## 5. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — immutable `ClockOptions` record and `switch` expressions.
- **GUI & Time APIs**: `javax.swing`, `java.time.Clock`, `java.time.Instant`, `java.time.ZoneId`, `java.time.format.DateTimeFormatter`, `java.util.Properties` — standard JDK only.
- **Testing & Quality**: JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google-style Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Database Required**: No.
- **Internet / External Service Required**: No.

---

## 6. Folder Structure
```text
02-Digital-Clock-UI/
├── config/checkstyle.xml
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/java/dev/javaprojects/digitalclock/
    │   ├── ClockFormatter.java
    │   ├── ClockFrame.java
    │   ├── ClockOptions.java
    │   ├── Main.java
    │   └── Settings.java
    └── test/java/dev/javaprojects/digitalclock/
        └── DigitalClockTest.java
```

---

## 7. Prerequisites
- **JDK 21+** (`java` and `javac`)
- A graphical display to launch the Swing window (headless environments automatically skip the Swing smoke test and can run `--snapshot`)

---

## 8. Build and Run

### Windows (PowerShell / CMD)
```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp clean verify -Pquality
java -jar target\digital-clock-ui-1.0.0.jar
java -jar target\digital-clock-ui-1.0.0.jar --snapshot
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/digital-clock-ui-1.0.0.jar
```

---

## 9. Testing Instructions
```bash
./mvnw -B -ntp clean verify
```
The UI smoke test automatically verifies frame construction and label update on a non-headless display (`Assumptions.assumeFalse(GraphicsEnvironment.isHeadless())`). On headless Linux servers, run under `xvfb-run -a`. JaCoCo report: `146/201` lines covered on logic/UI classes excluding `Main`.

---

## 10. Demo Evidence
Non-GUI snapshot output captured from `java -jar target\digital-clock-ui-1.0.0.jar --snapshot`:

```text
23:49:24 | Wednesday, 25 November 2026
```

UI smoke test (`DigitalClockTest.uiSmokeTestFrameBuildsAndUpdatesOnTick`) executed on a live non-headless Windows display (`Tests run: 5, Failures: 0, Errors: 0, Skipped: 0`).

---

## 11. Known Limitations
- Interactive mouse clicks on the theme and timezone buttons were verified structurally via EDT construction and `refreshTick()`; full visual layout rendering relies on Swing's default Look & Feel.
- Only the six built-in selector keys (`Local`, `UTC`, `UTC-05:00`, `UTC+01:00`, `UTC+06:00`, `UTC+09:00`) appear in the UI dropdown, though `ClockFormatter.resolveZone` accepts any valid `ZoneId`.

---

## 12. Testing Status
- **Built**: Yes (`maven.compiler.release=21` compiled with `JBR-25.0.2`, `-Xlint:all -Werror`, zero warnings; Checkstyle + SpotBugs `-Pquality` passed with 0 findings).
- **Run**: Yes (`--snapshot` CLI output and Swing EDT smoke test executed on non-headless display).
- **Tested**: 5 / 5 JUnit 5 tests passed (0 failed, 0 skipped).
- **Unverified**: Visual inspection of interactive button clicks by a human observer.
