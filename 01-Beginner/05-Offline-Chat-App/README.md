# 05-Offline-Chat-App

A 100% offline rule-based Java 21 console chatbot supporting wildcard pattern rules, slash commands, timestamped transcript persistence, input truncation, and deterministic seeded replies.

---

## 1. Overview
**05-Offline-Chat-App** provides an interactive local conversation loop between a user (`"You"` by default, customizable via `/name <new>`) and a rule-based bot (`"Bot"`). Rules loaded from `rules.txt` (`pattern => reply1 | reply2`) support `*` wildcard capture, `#` comments, `{time}` / `{date}` clock expansion, and fallback responses when no rule matches.

---

## 2. Problem Statement
Learners exploring chatbot architectures often jump straight to networked APIs before mastering deterministic pattern matching, safe command parsing, transcript serialization, and testable clock/random injection.

---

## 3. Objectives
- Match patterns case-insensitively with `*` wildcards and capture tokens (`{1}`, `{*}`).
- Parse slash commands (`/help`, `/history [n]`, `/clear`, `/save`, `/name <new>`, `/exit`) cleanly regardless of extra whitespace.
- Timestamp every message with an injectable `java.time.Clock` and persist history to `chat_history.txt`.
- Enforce clean input boundaries: ignore empty lines and truncate messages longer than 1000 characters with an explicit notice.

---

## 4. Features
- **Local Rule File (`rules.txt`)**: Ships a default resource rule set and supports custom `rules.txt` files while reporting malformed lines with exact 1-based line numbers.
- **Seedable Reply Selection**: Injects `RandomGenerator` into `RuleEngine` for reproducible test outputs.
- **Time & Date Awareness**: Answers local time and date queries via the injected `Clock`.
- **Escaped Transcript Storage**: `HistoryStore` escapes `|`, `\`, and newlines so arbitrary chat messages survive save/reload cleanly.

---

## 5. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — sealed `ParsedInput` hierarchy, records (`Message`, `Rule`), pattern matching.
- **Core APIs**: `java.time.Clock`, `java.util.random.RandomGenerator`, `java.util.regex.Pattern`, `java.nio.file.Files` — standard JDK only.
- **Testing & Quality**: JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google-style Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Database Required**: No (local `chat_history.txt`).
- **Internet / External Service Required**: No (strictly offline).

---

## 6. Folder Structure
```text
05-Offline-Chat-App/
├── config/checkstyle.xml
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/
    │   ├── java/dev/javaprojects/offlinechat/
    │   │   ├── ChatSession.java
    │   │   ├── CommandParser.java
    │   │   ├── HistoryStore.java
    │   │   ├── Main.java
    │   │   ├── Message.java
    │   │   ├── Rule.java
    │   │   └── RuleEngine.java
    │   └── resources/
    │       └── rules.txt
    └── test/java/dev/javaprojects/offlinechat/
        └── OfflineChatTest.java
```

---

## 7. Prerequisites
- **JDK 21+** (`java` and `javac`)
- No network access or database required

---

## 8. Build and Run

### Windows (PowerShell / CMD)
```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp clean verify -Pquality
java -jar target\offline-chat-app-1.0.0.jar
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/offline-chat-app-1.0.0.jar
```

---

## 9. Testing Instructions
```bash
./mvnw -B -ntp clean verify
```
JaCoCo coverage across non-`Main` classes: `218/291` lines (`74.9%`).

---

## 10. Demo Evidence
Captured from executing `java -jar target\offline-chat-app-1.0.0.jar` with scripted commands and messages:

```text
=== Offline Chat App ===
Loaded 13 rule(s) and 0 history message(s). Type /help for commands.
You> Commands: /help, /history [n], /clear, /save, /name <new>, /exit
You> [2026-11-25 23:49:24] Bot: Hello! How can I help you today?
You> [2026-11-25 23:49:24] Bot: Nice to meet you, Alex! You can also run /name Alex to update your label.
You> [2026-11-25 23:49:24] Bot: It is currently 23:49:24.
You> Display name updated to 'Alex'.
Alex> [2026-11-25 23:49:24] You: My name is Alex
[2026-11-25 23:49:24] Bot: Nice to meet you, Alex! You can also run /name Alex to update your label.
[2026-11-25 23:49:24] You: What time is it?
[2026-11-25 23:49:24] Bot: It is currently 23:49:24.
Alex> History saved. Goodbye!
```

---

## 11. Known Limitations
- Rules match linearly in file order (first matching pattern wins) using `*` wildcards rather than NLP intent classification.
- `/clear` clears the in-memory session history until `/save` or `/exit` writes the updated list to `chat_history.txt`.

---

## 12. Testing Status
- **Built**: Yes (`maven.compiler.release=21` compiled with `JBR-25.0.2`, `-Xlint:all -Werror`, zero warnings; Checkstyle + SpotBugs `-Pquality` passed with 0 findings).
- **Run**: Yes (interactive REPL demo with commands, wildcard capture, time reply, and persisted exit verified).
- **Tested**: 4 / 4 JUnit 5 tests passed (0 failed, 0 skipped).
- **Unverified**: None.
