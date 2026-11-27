# 16-Voice-Command-App

An offline Java 21 voice and text command assistant built around a pluggable `Recognizer` abstraction, Vosk speech recognition (`TargetDataLine` + restricted command grammar), deterministic phrase normalization (politeness stripping & English number words), confidence gating, asynchronous timers, and persistent JSON notes.

---

## 1. Overview
**16-Voice-Command-App** decouples command capture (`Recognizer`: `VoskRecognizer`, `TextInputRecognizer`, `FakeRecognizer`) from text normalization and intent extraction (`CommandParser`), dispatch and confidence checks (`CommandRegistry`), JSON persistence (`NoteStore`), and background countdowns (`TimerService`). When no downloaded Vosk model or microphone capture line is available, the application automatically switches to interactive `--text` mode.

---

## 2. Problem Statement
Voice-driven utilities frequently fail catastrophically when microphone hardware or offline acoustic models are absent, lack strict confidence filtering before side-effecting commands, or tie parsing logic directly to native audio streams that cannot be unit-tested deterministically.

---

## 3. Objectives
- Support both microphone Vosk capture (16 kHz, 16-bit mono PCM with restricted grammar and word confidence scoring) and interactive `--text` fallback mode.
- Normalize spoken/typed commands (lowercasing, filler/politeness prefix & suffix removal, English number words `"five"`/`"twenty-five"` to digits) across 8 core intents (`time`, `date`, `add note`, `list notes`, `open notes`, `set timer`, `help`, `stop listening`).
- Enforce configurable recognition confidence thresholds via `FakeRecognizer` and `CommandRegistry`, safely replying `"I didn't understand ..."` on unrecognized input.
- Ship SHA-256 verified model download scripts (`scripts/fetch_vosk_model.sh` and `.ps1`) without committing large model archives.

---

## 4. Features
- **Pluggable Recognizer Interface (`Recognizer`)**: Swaps seamlessly between `VoskRecognizer` (microphone + Vosk), `TextInputRecognizer` (stdin / `Reader`), and `FakeRecognizer` (test inputs with arbitrary confidence scores).
- **Robust Normalization (`CommandParser`)**: Handles 30+ natural variations (`"Please what time is it?"`, `"Could you set a timer for twenty-five minutes"`, `"remember buy bread"`).
- **Persistent JSON Notes (`NoteStore`)**: Atomic temp-file writes in UTF-8 with injected `Clock` timestamps.
- **Asynchronous Timers (`TimerService`)**: Named daemon scheduler thread with injectable `DelayScheduler` for instant deterministic tests; optional console `--speak` feedback off by default.

---

## 5. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — sealed/record types (`RecognitionResult`, `ParsedCommand`, `ExecutionResult`, `NoteEntry`, `ScheduledTimer`), switch expressions, text blocks.
- **Offline Speech Recognition**: `com.alphacephei:vosk:0.3.45` — official Java/JNA binding required by spec.
- **JSON**: `com.fasterxml.jackson.core:jackson-databind:2.23.0` — notes serialization and Vosk word-confidence JSON parsing.
- **Packaging & Quality**: `maven-shade-plugin` (`3.6.2`), JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Internet / External Service Required**: Runtime execution is 100% offline; fetching the optional acoustic model (`vosk-model-small-en-us-0.15.zip`) requires one-time download via `scripts/fetch_vosk_model.(sh|ps1)`.

---

## 6. Folder Structure
```text
16-Voice-Command-App/
├── config/checkstyle.xml
├── scripts/
│   ├── fetch_vosk_model.ps1
│   └── fetch_vosk_model.sh
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/java/dev/javaprojects/voicecommand/
    │   ├── CommandParser.java
    │   ├── CommandRegistry.java
    │   ├── FakeRecognizer.java
    │   ├── Main.java
    │   ├── NoteStore.java
    │   ├── Recognizer.java
    │   ├── TextInputRecognizer.java
    │   ├── TimerService.java
    │   ├── VoiceException.java
    │   └── VoskRecognizer.java
    └── test/java/dev/javaprojects/voicecommand/
        └── VoiceCommandTest.java
```

---

## 7. Prerequisites
- **JDK 21+** (`java` and `javac`)
- Optional microphone + extracted model for live `--mic` speech mode (`./scripts/fetch_vosk_model.ps1` or `sh`, verifying SHA-256 `30f26242c4eb449f948e42cb302dd7a686cb29a3423a8367f99ff41780942498`).

---

## 8. Build and Run

### Windows (PowerShell / CMD)
```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp clean verify -Pquality
java -jar target\voice-command-app-1.0.0.jar --text
java -jar target\voice-command-app-1.0.0.jar --demo
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/voice-command-app-1.0.0.jar --text
java -jar target/voice-command-app-1.0.0.jar --demo
```

---

## 9. Testing Instructions
```bash
./mvnw -B -ntp clean verify -Pquality
```
JaCoCo line coverage across all non-`Main` classes is `333/422` (`78.9%`), with `CommandParser` at `95.8%` (`137/143`), `CommandRegistry` at `93.2%` (`82/88`), and `NoteStore` at `86.8%` (`33/38`). Tests verify a 35-phrase parser matrix, English number-word conversion (`"five"` -> `5`, `"twenty-five"` -> `25`), unknown phrases returning `"didn't understand"`, low-confidence rejection via `FakeRecognizer`, note persistence across store instances, Vosk JSON word-confidence parsing, missing-model error handling, and full `--text` mode end-to-end execution.

---

## 10. Demo Evidence
Captured from real invocations of `target\voice-command-app-1.0.0.jar`:

```text
> java -jar target\voice-command-app-1.0.0.jar --demo
Current time: 19:46:36
Added note #1: Buy coffee beans
Saved notes (1):
#1 [2026-11-25T19:46:36.765570100Z] Buy coffee beans
[TIMER] #1 (5 min) completed!
Timer #1 set for 5 minute(s).
I didn't understand "turn on disco lights". Say 'help' for commands.
Stopping listener. Goodbye!
DemoSummary notesPersisted=1

> java -jar target\voice-command-app-1.0.0.jar --mic --model nonexistent
Error: Vosk model directory not found: nonexistent. Run scripts/fetch_vosk_model.(sh|ps1) or use --text mode.
(Exit code: 2)
```

---

## 11. Known Limitations & Honest Status Notes
- Because the 41 MB acoustic model archive is not downloaded into the repository and live microphone voice input is not exercised in automated runs, real-time Vosk acoustic recognition quality against `TargetDataLine` is **UNVERIFIED** here.
- Optional TTS feedback (`--speak`) prints `[SPEAK] ...` lines cleanly without invoking platform-specific external speech binaries.

---

## 12. Testing Status
- **Built**: Yes (`maven.compiler.release=21` compiled with `-Xlint:all -Werror`, zero warnings; Checkstyle + SpotBugs `-Pquality` passed with 0 findings).
- **Run**: Yes (`--demo` scripted session + `--mic --model nonexistent` fail-fast error exit `2`).
- **Tested**: 5 / 5 JUnit 5 tests passed (0 failed, 0 skipped).
- **Unverified**: Live microphone + Vosk acoustic recognition quality (`VoskRecognizer` hardware path), as neither a downloaded model archive nor spoken microphone test audio was supplied during automated verification.
