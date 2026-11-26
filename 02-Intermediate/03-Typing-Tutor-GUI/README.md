# 03-Typing-Tutor-GUI

A Java 21 Swing typing tutor with JSON lesson validation (`lessons/*.json`), live styled `JTextPane` character feedback, an on-screen QWERTY keyboard guide, pause-aware WPM/accuracy metrics, 1–3 star ratings, backspace toggle, and per-user SQLite progress persistence.

---

## 1. Overview
**03-Typing-Tutor-GUI** pairs a pure typing state machine (`TypingSession`) with Jackson-validated lesson packs (`LessonRepository`), SQLite progress storage (`ProgressStore`), and an interactive Swing UI (`TutorFrame` + `KeyboardPanel`).

---

## 2. Problem Statement
Typing tutors often couple keystroke timing directly to UI timers, count paused wall-clock intervals against WPM, lack configurable backspace rules, or lose per-user personal bests across restarts.

---

## 3. Objectives
- Load and validate lesson JSON packs (`home_row`, `top_row`, `bottom_row`, `numbers`, `punctuation`, `words`, `sentences`).
- Isolate typing metrics, pause accounting, backspace rules, and star scoring in `TypingSession` using an injectable `java.time.Clock`.
- Render per-character coloring (`CORRECT`, `WRONG`, `CURRENT`, `PENDING`) in a `JTextPane` alongside an active-key QWERTY panel.
- Persist best WPM, accuracy, stars, and attempt counts per user and lesson inside SQLite transactions.

---

## 4. Features
- **7 Bundled Lessons + `--lessons` Custom Folder**: Validated by `LessonRepository` with duplicate-ID and schema checks.
- **Styled Prompt & Keyboard Guide**: Green correct, red-highlighted wrong, and bold underlined active character in `TutorFrame`, synced with next-key highlighting in `KeyboardPanel`.
- **Pause-Safe WPM & Accuracy**: Subtract paused nanoseconds cleanly from active time; count total keystrokes vs errors accurately even when backspace corrects mistakes.
- **Backspace Mode Toggle & Star Ratings**: `Allow Backspace` checkbox; awards 3 stars (`>=95%` accuracy and `>= targetWpm`), 2 stars (`>=85%` accuracy and `>=75% * targetWpm`), or 1 star.
- **SQLite Progress Store**: Transactional `ON CONFLICT(username, lesson_id)` upsert retaining highest WPM, accuracy, and stars.

---

## 5. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — `Lesson` & `ProgressRecord` records, enum `switch` expressions, text blocks.
- **UI**: JDK Swing (`javax.swing.JTextPane`, `JPanel`, `javax.swing.Timer`) — zero external GUI dependencies.
- **JSON Parsing**: Jackson (`com.fasterxml.jackson.databind:jackson-databind:2.23.0`) — required by spec to parse and validate `lessons/*.json`.
- **Database**: SQLite (`org.xerial:sqlite-jdbc:3.54.1.0`) — required by spec to persist per-user per-lesson scores.
- **Packaging & Quality**: `maven-shade-plugin` (`3.6.2`), JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Internet / External Service Required**: No.

---

## 6. Folder Structure
```text
03-Typing-Tutor-GUI/
├── config/checkstyle.xml
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/
    │   ├── java/dev/javaprojects/typingtutor/
    │   │   ├── KeyboardPanel.java
    │   │   ├── Lesson.java
    │   │   ├── LessonRepository.java
    │   │   ├── Main.java
    │   │   ├── ProgressStore.java
    │   │   ├── TutorFrame.java
    │   │   ├── TypingSession.java
    │   │   └── TypingTutorException.java
    │   └── resources/lessons/
    │       ├── 01_home_row.json
    │       ├── 02_top_row.json
    │       ├── 03_bottom_row.json
    │       ├── 04_numbers.json
    │       ├── 05_punctuation.json
    │       ├── 06_words.json
    │       └── 07_sentences.json
    └── test/java/dev/javaprojects/typingtutor/
        └── TypingTutorTest.java
```

---

## 7. Prerequisites
- **JDK 21+** (`java` and `javac`)
- Desktop display (`GraphicsEnvironment.isHeadless() == false`) to launch the Swing window (use `--snapshot` for headless CLI verification)

---

## 8. Build and Run

### Windows (PowerShell / CMD)
```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp clean verify -Pquality
java -jar target\typing-tutor-gui-1.0.0.jar
java -jar target\typing-tutor-gui-1.0.0.jar --snapshot
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/typing-tutor-gui-1.0.0.jar
java -jar target/typing-tutor-gui-1.0.0.jar --snapshot
```

---

## 9. Testing Instructions
```bash
./mvnw -B -ntp clean verify -Pquality
```
JaCoCo line coverage across non-`Main` classes is `370/511` lines (`72.4%`), and across core domain/repository/persistence classes (`TypingSession`, `LessonRepository`, `ProgressStore`, `Lesson`) is `198/261` lines (`75.9%`). The Swing `TutorFrame` EDT completion smoke test uses `Assumptions.assumeFalse(GraphicsEnvironment.isHeadless())`.

---

## 10. Demo Evidence
Captured from real executions of the shaded JAR (`target\typing-tutor-gui-1.0.0.jar`):

```text
> java -jar target\typing-tutor-gui-1.0.0.jar --snapshot
Loaded 7 lessons. Sample [home-row]: "Home Row Drill" (target 30 WPM, initial accuracy 100.0%)

> java -jar target\typing-tutor-gui-1.0.0.jar --lessons does_not_exist
SEVERE: Failed to load lessons
dev.javaprojects.typingtutor.TypingTutorException: Lessons directory does not exist: does_not_exist
Lesson error: Lessons directory does not exist: does_not_exist
(Exit code: 1)
```

---

## 11. Known Limitations
- Passing `--enable-native-access=ALL-UNNAMED` avoids JVM native-access warnings emitted by `sqlite-jdbc` on JDK 22+.
- On headless environments without a display server (`xvfb-run` on Linux), GUI launch exits non-zero cleanly and recommends `--snapshot`.

---

## 12. Testing Status
- **Built**: Yes (`maven.compiler.release=21` compiled with `JBR-25.0.2`, `-Xlint:all -Werror`, zero warnings; Checkstyle + SpotBugs `-Pquality` passed with 0 findings).
- **Run**: Yes (`--snapshot`, missing-directory error path, and EDT `TutorFrame` lesson completion smoke test).
- **Tested**: 3 / 3 JUnit 5 tests passed (0 failed, 0 skipped).
- **Unverified**: Manual visual/mouse interaction on the live desktop window beyond the automated EDT `TutorFrame` smoke test.
