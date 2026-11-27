# 18-Reminder-Alarm-App

A Java 21 multi-threaded console alarm and reminder scheduler backed by a `ReentrantLock` + `Condition.awaitNanos()` scheduler thread (zero busy-wait polling), procedural `SourceDataLine` sine-tone synthesis, 5-minute snoozes (max 3), UTF-8 JSON persistence, and missed-alarm startup reporting.

---

## 1. Overview
**18-Reminder-Alarm-App** decouples immutable alarm schedule rules (`AlarmRule`) and next-occurrence / missed-alarm math (`NextFire`) from a single event-driven background scheduler (`AlarmScheduler`), JSON serialization (`AlarmStore`), and procedural audio playback (`AudioPlayer`).

---

## 2. Problem Statement
Console alarm utilities frequently waste CPU in `Thread.sleep` polling loops, suffer race conditions during concurrent add/remove mutations, drift across weekdays, allow unbounded snoozing, or ship large binary sound assets instead of generating clean PCM tones on the fly.

---

## 3. Objectives
- Support named alarms with target `LocalTime`, optional weekday repetition (`Mon`–`Sun`), enabled toggle, and snooze tracking (`5` min, capped at `3` consecutive snoozes).
- Wait cleanly on `Condition.await()` / `Condition.awaitNanos()` until the next earliest fire time (zero polling), waking immediately when rules are modified or removed.
- Synthesize crisp fade-enveloped 16-bit PCM sine waves directly in code through `javax.sound.sampled.SourceDataLine` (`SoundAudioPlayer`) behind an injectable `AudioPlayer` interface (`NullAudioPlayer` for deterministic tests).
- Persist alarms and last-active UTC timestamp in JSON (`AlarmStore`), reporting missed alarms at startup and supporting `"s = snooze, d = dismiss"` prompting.

---

## 4. Features
- **Condition-Based Scheduler (`AlarmScheduler`)**: Thread-safe `ReentrantLock` schedule map; waking only on schedule changes, clock signals, or next exact deadline, and joining in well under 1 second on `stop()`.
- **Pure Calendar Rules (`NextFire`)**: Handles later-today, tomorrow wrap, weekday set lookup, and offline downtime missed-alarm discovery via injected `Clock` and `ZoneId`.
- **Procedural Sine Synthesis (`SoundAudioPlayer`)**: Zero committed audio binaries; generates 44.1 kHz 16-bit mono PCM audio with ramp envelope.
- **Interactive CLI & `--demo`**: Commands `add <HH:mm> <label> [MON,TUE]`, `list`, `s`, `d`, `del <id>`, `quit`, plus deterministic `--demo` run.

---

## 5. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — immutable records (`AlarmRule`, `LoadedState`), switch expressions, text blocks.
- **Audio & Concurrency**: JDK `javax.sound.sampled` + `java.util.concurrent.locks` (`ReentrantLock`, `Condition`).
- **JSON Persistence**: `com.fasterxml.jackson.core:jackson-databind:2.23.0`.
- **Packaging & Quality**: `maven-shade-plugin` (`3.6.2`), JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Internet / External Service Required**: No.

---

## 6. Folder Structure
```text
18-Reminder-Alarm-App/
├── config/checkstyle.xml
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/java/dev/javaprojects/alarmapp/
    │   ├── AlarmException.java
    │   ├── AlarmRule.java
    │   ├── AlarmScheduler.java
    │   ├── AlarmStore.java
    │   ├── AudioPlayer.java
    │   ├── Main.java
    │   └── NextFire.java
    └── test/java/dev/javaprojects/alarmapp/
        └── AlarmAppTest.java
```

---

## 7. Prerequisites
- **JDK 21+** (`java` and `javac`)
- System audio mixer for audible `SourceDataLine` tones (or pass `--silent` to silence playback)

---

## 8. Build and Run

### Windows (PowerShell / CMD)
```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp clean verify -Pquality
java -jar target\reminder-alarm-app-1.0.0.jar
java -jar target\reminder-alarm-app-1.0.0.jar --demo
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/reminder-alarm-app-1.0.0.jar
java -jar target/reminder-alarm-app-1.0.0.jar --demo
```

---

## 9. Testing Instructions
```bash
./mvnw -B -ntp clean verify -Pquality
```
JaCoCo line coverage across all non-`Main` classes is `253/316` (`80.1%`), with `AlarmScheduler` at `81.8%` (`126/154`), `NextFire` at `87.9%` (`29/33`), and `AlarmStore` at `84.9%` (`62/73`). Tests verify later-today/tomorrow/specific-weekday computation, disabled alarm suppression, 3-snooze cap enforcement, fake-clock manual-advance wakeups without polling, waking a parked scheduler when adding a sooner alarm, `< 1s` `stop()` thread join, JSON persistence + startup missed-alarm detection, and an 8-thread concurrent add/remove stress test.

---

## 10. Demo Evidence
Captured from real invocations of `target\reminder-alarm-app-1.0.0.jar`:

```text
> java -jar target\reminder-alarm-app-1.0.0.jar --demo
Triggered: Morning Standup -> s = snooze, d = dismiss
Demo Loaded=1 SinePcmBytes=8820 Snoozes=1 DismissedSnoozeReset=0

> java -jar target\reminder-alarm-app-1.0.0.jar --badflag
Error: Unknown option: --badflag
(Exit code: 2)
```

---

## 11. Known Limitations & Honest Status Notes
- Automated verification uses `NullAudioPlayer` alongside byte-level verification of `SoundAudioPlayer.generateSinePcm(...)`; actual audible speaker chime loudness via hardware `SourceDataLine` is not aurally verified in automated runs.
- Default alarm storage lives at `~/.alarm-app/alarms.json` unless overridden via `--file <path>`.

---

## 12. Testing Status
- **Built**: Yes (`maven.compiler.release=21` compiled with `-Xlint:all -Werror`, zero warnings; Checkstyle + SpotBugs `-Pquality` passed with 0 findings).
- **Run**: Yes (`--demo` verifying JSON persistence, Condition wakeups, snooze/dismiss, and sine PCM synthesis; `--badflag` returning exit code `2`).
- **Tested**: 6 / 6 JUnit 5 tests passed (0 failed, 0 skipped), including 8-thread concurrent add/remove stress test and `< 1s` scheduler join check.
- **Unverified**: Live audible speaker chime listening via hardware `SourceDataLine` (procedural PCM synthesis buffer verified in tests).
