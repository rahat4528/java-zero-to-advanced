# 11-Quiz-Game-UI

A Java 21 Swing multiple-choice quiz application with Start/Question/Score screens, progress tracking, instant green/red feedback, seeded question/option shuffling, 30 bundled original questions, and a persisted Top-10 leaderboard.

---

## 1. Overview
**11-Quiz-Game-UI** separates quiz state management (`QuizEngine`, `QuestionLoader`, `HighScoreStore`) from Swing presentation (`MainFrame`). Players enter their name, choose a category (`All Categories`, `Java`, `Computer Science`, or `Science`) and question count, answer 4-option questions with live progress and color feedback, and view their percentage score against a persisted Top-10 leaderboard.

---

## 2. Problem Statement
UI-coupled trivia apps frequently embed scoring and file parsing inside button callbacks, lose track of the correct answer index when shuffling choices, and accept malformed question banks silently.

---

## 3. Objectives
- Validate `questions.txt` (`category|question|A|B|C|D|answerIndex`) strictly and fail fast with line numbers on malformed rows.
- Ship 30 original questions across 3 categories (`Java`, `Computer Science`, `Science`).
- Shuffle both questions and options while preserving the mapped `answerIndex`.
- Display Start, Question (progress bar + 4 answer buttons + instant green/red highlight + Next), and Score + Top-10 leaderboard screens in Swing.
- Keep `QuizEngine` and stores completely free of `javax.swing` imports.

---

## 4. Features
- **Pure `QuizEngine` State Machine**: Prevents double-answering and tracks score, progress, and percentage rounding.
- **Seeded Option Shuffling**: `Question.withShuffledOptions(Random)` re-maps `answerIndex` deterministically.
- **Persisted Top-10 Leaderboard**: `HighScoreStore` sorts descending by percentage and score and trims to top 10.
- **CLI Validation Flag**: `--validate` verifies the question bank cleanly without requiring a window.

---

## 5. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — records (`Question`, `HighScoreEntry`, `AnswerFeedback`), `CardLayout` Swing UI.
- **Core APIs**: `javax.swing`, `java.awt.CardLayout`, `java.nio.file.Files`, `java.time.Clock` — standard JDK only.
- **Testing & Quality**: JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google-style Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Database Required**: No (`questions.txt` and `highscores.txt`).
- **Internet / External Service Required**: No.

---

## 6. Folder Structure
```text
11-Quiz-Game-UI/
├── config/checkstyle.xml
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/
    │   ├── java/dev/javaprojects/quizgame/
    │   │   ├── HighScoreStore.java
    │   │   ├── Main.java
    │   │   ├── MainFrame.java
    │   │   ├── Question.java
    │   │   ├── QuestionLoader.java
    │   │   ├── QuizEngine.java
    │   │   └── QuizException.java
    │   └── resources/
    │       └── questions.txt
    └── test/java/dev/javaprojects/quizgame/
        └── QuizGameTest.java
```

---

## 7. Prerequisites
- **JDK 21+** (`java` and `javac`)
- Graphical display for Swing UI mode (headless CI automatically skips the Swing smoke test and supports `--validate`)

---

## 8. Build and Run

### Windows (PowerShell / CMD)
```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp clean verify -Pquality
java -jar target\quiz-game-ui-1.0.0.jar
java -jar target\quiz-game-ui-1.0.0.jar --validate
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/quiz-game-ui-1.0.0.jar
```

---

## 9. Testing Instructions
```bash
./mvnw -B -ntp clean verify
```
JaCoCo coverage across non-`Main` classes: `404/436` lines (`92.7%`), including full Swing quiz play-through on the EDT.

---

## 10. Demo Evidence
CLI validation run (`java -jar target\quiz-game-ui-1.0.0.jar --validate`):
```text
Loaded and validated 30 questions.
```

Automated Swing UI smoke test (`QuizGameTest.uiSmokeTestPlaysThroughCompleteQuiz`) executed on the live non-headless Windows display (`Tests run: 4, Failures: 0, Errors: 0, Skipped: 0`), stepping through 3 `Java` questions and verifying transition to the Score screen with persisted Top-10 leaderboard row creation.

---

## 11. Known Limitations
- On some third-party Look & Feels (for example macOS Aqua), explicit Swing button backgrounds may require custom UI delegates to display green/red fills identically to cross-platform Metal/Windows LAFs.

---

## 12. Testing Status
- **Built**: Yes (`maven.compiler.release=21` compiled with `JBR-25.0.2`, `-Xlint:all -Werror`, zero warnings; Checkstyle + SpotBugs `-Pquality` passed with 0 findings).
- **Run**: Yes (`--validate` CLI verification and full Swing UI smoke test executed on non-headless display).
- **Tested**: 4 / 4 JUnit 5 tests passed (0 failed, 0 skipped).
- **Unverified**: Visual inspection of rendered button colors across different OS Swing Look & Feels.
