# 20-Stopwatch-Timer-GUI

A Java 21 Swing stopwatch and countdown timer built around monotonic `TimeSource` models (`System.nanoTime`), lap/split tracking, best/worst lap comparison, and single-fire zero alerts.

---

## 1. Overview
**20-Stopwatch-Timer-GUI** separates monotonic timing logic from the Swing interface: `StopwatchModel` and `CountdownModel` compute elapsed and remaining durations strictly from an injected `TimeSource` interface (`System.nanoTime()` in production, an `AtomicLong` fake in tests), while a `javax.swing.Timer` refreshes the `StopwatchFrame` view on the EDT without accumulating timer tick drift.

---

## 2. Problem Statement
Timers that add `+10 ms` or `-1000 ms` inside GUI timer callbacks drift under UI thread stalls and trigger duplicate alerts when hovering at `00:00:00`. Computing elapsed and remaining nanoseconds directly from a monotonic clock source with a latched alert flag avoids drift and double-firing.

---

## 3. Objectives
- Measure stopwatch elapsed time at 10 ms precision (`HH:MM:SS.cc` / `MM:SS.cc`) using monotonic nanoseconds.
- Record lap splits and cumulative totals with best/worst lap calculation.
- Validate countdown inputs (`> 0` seconds), provide quick presets (`1`, `5`, `10` min), and fire completion alerts exactly once per cycle.
- Keep timing models free of `javax.swing` dependencies for fast deterministic unit testing.

---

## 4. Features
- **Stopwatch Tab**: Start/stop (pause/resume without drift), reset, lap splits (`LapRecord`), and `bestLapNumber()` / `worstLapNumber()` inspection.
- **Countdown Tab**: Hours/Minutes/Seconds spinners, quick presets (`1 min`, `5 min`, `10 min`), start/pause/reset (including reset while running), and single-fire `checkAndConsumeZeroAlert()` latch.
- **Headless CLI Snapshot Flag**: `--snapshot` formats a sample duration without opening a window.
- **Testable Monotonic `TimeSource`**: Functional interface injected into both models and the frame.

---

## 5. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — `LapRecord` record.
- **Core APIs**: `javax.swing` (GUI), `java.awt.GraphicsEnvironment`, `System.nanoTime()` — standard JDK only.
- **Testing & Quality**: JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google-style Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Database Required**: No.
- **Internet / External Service Required**: No.

---

## 6. Folder Structure
```text
20-Stopwatch-Timer-GUI/
├── config/checkstyle.xml
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/java/dev/javaprojects/stopwatch/
    │   ├── CountdownModel.java
    │   ├── Main.java
    │   ├── StopwatchFrame.java
    │   ├── StopwatchModel.java
    │   └── TimeSource.java
    └── test/java/dev/javaprojects/stopwatch/
        └── StopwatchTimerTest.java
```

---

## 7. Prerequisites
- **JDK 21+** (`java` and `javac`)
- Desktop display session for GUI mode (`--snapshot` works in headless shells)
- No database or external network required

---

## 8. Build and Run

### Windows (PowerShell / CMD)
```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp clean verify -Pquality
java -jar target\stopwatch-timer-gui-1.0.0.jar
java -jar target\stopwatch-timer-gui-1.0.0.jar --snapshot
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/stopwatch-timer-gui-1.0.0.jar
java -jar target/stopwatch-timer-gui-1.0.0.jar --snapshot
```

---

## 9. Testing Instructions
```bash
./mvnw -B -ntp clean verify -Pquality
```
JaCoCo line coverage across pure timing models (`StopwatchModel`, `LapRecord`, `CountdownModel`): `95/106` lines (`89.6%`); across all non-`Main` classes including Swing UI/renderers: `205/306` lines (`67.0%`).

---

## 10. Demo Evidence
Captured from executing `java -jar target\stopwatch-timer-gui-1.0.0.jar --snapshot`:

```text
Stopwatch 1234ms -> 00:00:01.23
```

---

## 11. Known Limitations
- Full countdown completion buzzer (`Toolkit.beep()`), window title flash, and visual table row highlight styling were not audited manually in an interactive desktop session; the EDT smoke test verifies model wiring and display label updates cleanly.
- Pure model unit tests run deterministically with a fake `TimeSource`, whereas live hardware timer jitter is governed by OS scheduling.

---

## 12. Testing Status
- **Built**: Yes (`maven.compiler.release=21` compiled with `JBR-25.0.2`, `-Xlint:all -Werror`, zero warnings; Checkstyle + SpotBugs `-Pquality` passed with 0 findings).
- **Run**: Yes (`--snapshot` formatting check passed; Swing `StopwatchFrame` smoke test constructed and updated controls on the EDT on a non-headless display).
- **Tested**: 3 / 3 JUnit 5 tests passed (0 failed, 0 skipped).
- **Unverified**: Interactive mouse clicks and audible `Toolkit.beep()` sound during live countdown completion in a desktop session.
