# 15-Quiz-Timer-App

A Java 21 Swing desktop quiz application with configurable categories/difficulties, per-question and overall countdown timers, 50/50 and +10s single-use lifelines, streak-based scoring, post-quiz answer review, SQLite attempt history, and 40 bundled original multiple-choice questions.

---

## 1. Overview
**15-Quiz-Timer-App** separates pure timed quiz state management (`QuizSession`), scoring math (`ScoreCalculator`), JSON bank parsing (`QuestionRepository`), and SQLite persistence (`HistoryStore`) from the Swing UI (`QuizFrame`). Countdown deadlines use an injected `java.time.Clock` (`SwingUtilities`/`javax.swing.Timer` refreshes UI display only), keeping all quiz logic deterministic and fast to test.

---

## 2. Problem Statement
Timed trivia applications frequently couple timer ticks to GUI loops, lose option correctness when shuffling answer choices, lack fair single-use lifelines, or omit review breakdowns and persistent score history across launches.

---

## 3. Objectives
- Configure quizzes by category (`Java`, `Algorithms`, `Networking`, `Databases`, or `All`), difficulty (`EASY`, `MEDIUM`, `HARD`, or `ALL`), count (`1..40`), per-question timer (`10..120` s), and optional overall quiz limit.
- Auto-advance timed-out questions as incorrect, reset active streaks, and compute `10 + remainingSeconds + (+2 per streak step from 3)` via `ScoreCalculator`.
- Support one-time `50/50` (eliminates exactly two wrong answers, never the right one) and `+10s` lifelines per quiz.
- Display a full post-quiz review table (`Your Answer` vs `Correct Answer`, points earned) and persist completed attempts in SQLite (`quiz_attempts`).

---

## 4. Features
- **Bundled Original Question Bank (`questions.json`)**: 40 original computer science questions across 4 categories and 3 difficulties, loaded and strictly validated with Jackson (`QuestionRepository`).
- **Deterministic State Machine (`QuizSession`)**: Seeded shuffling of both questions and option order while accurately tracking remapped `correctIndex`, single-use lifeline guards, and overall quiz expiration.
- **Live Countdown UI (`QuizFrame`)**: CardLayout transition across Setup, Play (`JProgressBar`, 4 option buttons, 50/50 & +10s controls), and Review + History split view.
- **SQLite History (`HistoryStore`)**: Versioned schema (`PRAGMA user_version = 1`), parameterized statements, explicit transactions, and UTC timestamps.

---

## 5. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — immutable records (`Question`, `ShuffledQuestion`, `AnswerOutcome`, `ReviewEntry`, `QuizAttempt`), switch expressions, text blocks.
- **Database**: `org.xerial:sqlite-jdbc:3.54.1.0` — local persistent history without an external DB server.
- **JSON**: `com.fasterxml.jackson.core:jackson-databind:2.23.0` — strict JSON question bank parsing.
- **Packaging & Quality**: `maven-shade-plugin` (`3.6.2`), JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Internet / External Service Required**: No.

---

## 6. Folder Structure
```text
15-Quiz-Timer-App/
├── config/checkstyle.xml
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/
    │   ├── java/dev/javaprojects/quiztimer/
    │   │   ├── HistoryStore.java
    │   │   ├── Main.java
    │   │   ├── Question.java
    │   │   ├── QuestionRepository.java
    │   │   ├── QuizException.java
    │   │   ├── QuizFrame.java
    │   │   ├── QuizSession.java
    │   │   └── ScoreCalculator.java
    │   └── resources/
    │       └── questions.json
    └── test/java/dev/javaprojects/quiztimer/
        └── QuizTimerTest.java
```

---

## 7. Prerequisites
- **JDK 21+** (`java` and `javac`)
- Desktop display for the interactive Swing window (`--snapshot` runs cleanly even without interactive clicks)

---

## 8. Build and Run

### Windows (PowerShell / CMD)
```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp clean verify -Pquality
java -jar target\quiz-timer-app-1.0.0.jar
java -jar target\quiz-timer-app-1.0.0.jar --snapshot
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/quiz-timer-app-1.0.0.jar
java -jar target/quiz-timer-app-1.0.0.jar --snapshot
```

---

## 9. Testing Instructions
```bash
./mvnw -B -ntp clean verify -Pquality
```
JaCoCo line coverage across all non-`Main` classes is `530/677` (`78.3%`), with `ScoreCalculator` at `100.0%` (`5/5`), `QuizSession` at `86.5%` (`167/193`), `QuestionRepository` at `82.0%` (`41/50`), and `HistoryStore` at `77.8%` (`77/99`). Tests verify scoring bonuses and negatives, per-question timeout auto-advancing, streak resets, 50/50 correctness across 25 seeds, `+10s` once guard, deterministic seeded shuffling with remapped indices, overall quiz limit expiration, loading all 40 bundled questions, SQLite persistence, and Swing EDT startup/transition smoke verification.

---

## 10. Demo Evidence
Captured from real invocations of `target\quiz-timer-app-1.0.0.jar`:

```text
> java -jar target\quiz-timer-app-1.0.0.jar --snapshot
BundledQuestions=40 SessionQuestions=4 Eliminated5050=2 BudgetAfterExtra=30s
Q1=30pts Q2TimedOut=true Q3=30pts Q4=30pts FinalScore=90 Correct=3/4 ReviewRows=4
SQLiteSavedId=1 RecentHistoryCount=1

> java -jar target\quiz-timer-app-1.0.0.jar --badflag
Error: Unknown option: --badflag
(Exit code: 2)
```

---

## 11. Known Limitations & Design Notes
- History is stored by default under `~/.quiz-timer-app/history.db` unless `--db <path>` is passed.
- Interactive multi-click Swing gameplay transitions are designed around `QuizSession`; automated GUI verification exercises setup-to-play card launch on the EDT rather than manual human mouse play.

---

## 12. Testing Status
- **Built**: Yes (`maven.compiler.release=21` compiled with `-Xlint:all -Werror`, zero warnings; Checkstyle + SpotBugs `-Pquality` passed with 0 findings).
- **Run**: Yes (`--snapshot` scripted run verifying 40 bundled questions, lifelines, timeout auto-advance, scoring, and SQLite history persistence; `--badflag` returning exit code `2`).
- **Tested**: 9 / 9 JUnit 5 tests passed (0 failed, 0 skipped).
- **Unverified**: Interactive human mouse/keyboard play inside the live Swing window (`QuizFrame` setup-to-play transition and disposal verified on EDT).
