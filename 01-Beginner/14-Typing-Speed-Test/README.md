# 14-Typing-Speed-Test

A Java 21 line-mode typing speed test measuring WPM, character-position accuracy, and per-character mistakes across three difficulty tiers with CSV score history.

---

## 1. Overview
**14-Typing-Speed-Test** loads original passages across `EASY`, `MEDIUM`, and `HARD` tiers from `passages.txt`, displays a 3-2-1 countdown, times line-mode user input using a monotonic `TimeSource` interface (`System::nanoTime` in production, fake clock in tests), computes `WPM = (chars / 5) / minutes` and `accuracy = correct / typed`, reports individual mistakes, and saves history to `scores.csv`.

---

## 2. Problem Statement
Console typing tests that rely on `System.currentTimeMillis()` or naive whole-string equality fail to pinpoint character mismatches, overflow on empty input (`0 / 0`), or break under wall-clock jumps.

---

## 3. Objectives
- Ship 12 original passages across `EASY`, `MEDIUM`, and `HARD` tiers in `passages.txt`.
- Compute `WPM` and positional character accuracy cleanly without divide-by-zero on empty input.
- Isolate monotonic timing behind a `TimeSource` interface for deterministic unit tests.
- Persist runs to `scores.csv` and display personal best score.

---

## 4. Features
- **3 Difficulty Tiers**: 4 original passages per tier (`EASY`, `MEDIUM`, `HARD`).
- **Positional Mistakes List**: Flags mismatches, extra characters, and missing trailing characters.
- **CSV History & Best Score**: Appends runs to `scores.csv` and reports personal best WPM.
- **`--no-countdown` Flag**: Allows quick scripted CLI testing alongside the interactive 3-2-1 countdown.

---

## 5. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — `Passage`, `ScoreEntry`, `AccuracyResult`, `TypingOutcome`, `Mistake` records.
- **Core APIs**: `java.nio.file.Files`, `java.time.Instant`, `java.util.Scanner`, `System.nanoTime()` — standard JDK only.
- **Testing & Quality**: JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google-style Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Database Required**: No (local `scores.csv`).
- **Internet / External Service Required**: No.

---

## 6. Folder Structure
```text
14-Typing-Speed-Test/
├── config/checkstyle.xml
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/
    │   ├── java/dev/javaprojects/typingspeed/
    │   │   ├── Difficulty.java
    │   │   ├── Main.java
    │   │   ├── Passage.java
    │   │   ├── PassageRepository.java
    │   │   ├── ScoreStore.java
    │   │   ├── TimeSource.java
    │   │   ├── TypingMetrics.java
    │   │   └── TypingTestException.java
    │   └── resources/
    │       └── passages.txt
    └── test/java/dev/javaprojects/typingspeed/
        └── TypingSpeedTest.java
```

---

## 6b. Line-Mode Scope Note
Standard Java `Scanner(System.in)` operates in **line mode** (buffered until Enter is pressed); real-time raw per-keystroke capture without a terminal UI library is intentionally out of scope for this Beginner CLI project (and implemented in `02-Intermediate/03-Typing-Tutor-GUI`).

---

## 7. Prerequisites
- **JDK 21+** (`java` and `javac`)
- No database or external network required

---

## 8. Build and Run

### Windows (PowerShell / CMD)
```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp clean verify -Pquality
java -jar target\typing-speed-test-1.0.0.jar
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/typing-speed-test-1.0.0.jar
```

---

## 9. Testing Instructions
```bash
./mvnw -B -ntp clean verify
```
JaCoCo coverage across non-`Main` classes: `123/143` lines (`86.0%`).

---

## 10. Demo Evidence
Captured from a timed 11.79-second execution of `java -jar target\typing-speed-test-1.0.0.jar --no-countdown` with one intentional typo (`gardem` vs `garden`):

```text
=== Typing Speed Test (Line Mode) ===
Select difficulty (1=EASY, 2=MEDIUM, 3=HARD) [1]:
Passage [EASY]:
The quick morning sun warmed the quiet garden path.

Type the passage above and press Enter when finished.
GO! >
Time: 11.79 s | WPM: 51.92 | Accuracy: 98.04% (50/51 chars)
Mistakes (1):
  - pos 45 (Mismatch): expected 'n', got 'm'
Best Score on Record: 51.92 WPM (98.0%)
```

---

## 11. Known Limitations
- Line-mode input starts timing when `"GO! > "` prints and stops when Enter is submitted; raw character-by-character live WPM updates require Swing or raw terminal mode.
- Accuracy uses strict index-by-index character comparison rather than edit-distance alignment.

---

## 12. Testing Status
- **Built**: Yes (`maven.compiler.release=21` compiled with `JBR-25.0.2`, `-Xlint:all -Werror`, zero warnings; Checkstyle + SpotBugs `-Pquality` passed with 0 findings).
- **Run**: Yes (timed line-mode CLI session with mistake reporting and `scores.csv` persistence verified).
- **Tested**: 4 / 4 JUnit 5 tests passed (0 failed, 0 skipped).
- **Unverified**: None.
