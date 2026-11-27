# 02-Java-Code-Editor

A Java 21 Swing tabbed code editor with a line-number row-header gutter, current-line highlight, JSON-driven incremental syntax highlighting (`java.json`, `cpp.json`, `python.json`) tracking multiline block comments and text blocks, bracket matching, auto-indent, `Ctrl+/` comment toggling, regex Find/Replace with replace-all count, light/dark JSON themes, UTF-8 BOM + CRLF/LF preservation, `UndoManager`, recent files, session restore, and external `WatchService` modification alerts.

---

## 1. Overview & Architecture
**02-Java-Code-Editor** cleanly isolates lexical state machines (`Tokenizer`), JSON language/theme grammars (`LanguageDefinition`, `ThemePalette`), regex search/replace (`FindEngine`), BOM/EOL I/O (`DocumentIO`), and bracket/indent helpers (`EditorAlgorithms`) from Swing views (`EditorFrame`, `EditorTab`, `LineNumberGutter`). See [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) for architecture diagrams and the 1 MiB highlighting cap rationale.

---

## 2. Problem Statement
Desktop text editors built atop raw Swing panes frequently block the EDT re-lexing entire multi-megabyte documents per keystroke, misclassify `//` inside string literals, strip UTF-8 BOM or Windows CRLF line endings on save, fail to match brackets accurately across comments, or silently lose unsaved modifications on close.

---

## 3. Objectives
- Highlight Java (default), C++, and Python from validated JSON grammars (`languages/*.json`) using an incremental line-state tokenizer (`LineState` convergence stops re-lexing early) capped at `1 MiB` (`1,048,576` bytes).
- Preserve exact UTF-8 BOM presence and `CRLF` vs `LF` line endings across load/save cycles (`DocumentIO`).
- Implement token-aware bracket matching (`()`, `[]`, `{}`), auto-indentation, `Ctrl+/` line comment toggles, regex/whole-word Find/Replace, Go-to-Line, font zoom, undo/redo, JSON themes (`light`/`dark`), recent files, session restore, dirty-close confirmations, and external `WatchService` alerts.

---

## 4. Features
- **Incremental State-Machine Lexer (`Tokenizer`)**: Distinguishes keywords, types, comments (`//`, `/* ... */`, `#`), single/double strings with escapes (`//` inside quotes stays green string!), multiline `"""` text blocks, and numbers.
- **Regex Search Engine (`FindEngine`)**: Supports literal/regex, case-sensitive, whole-word (`\b`), next match selection, and counted Replace All.
- **BOM & Line-Ending Safety (`DocumentIO`)**: Detects `EF BB BF` UTF-8 BOM and `\r\n` vs `\n` on load and restores exact original bytes on save.
- **Responsive Desktop Chrome (`EditorFrame`, `LineNumberGutter`)**: Tabbed editor with dynamic digit-width gutter, highlight themes from JSON, and daemon `FileWatcherService`.

---

## 5. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — immutable records (`LanguageDefinition`, `TokenSpan`, `LineResult`, `Match`, `ReplaceResult`, `LoadedDocument`, `State`, `ThemePalette`), switch expressions, text blocks.
- **JSON Config**: `com.fasterxml.jackson.core:jackson-databind:2.23.0` — language specs, color themes, and settings/session JSON.
- **Packaging & Quality**: `maven-shade-plugin` (`3.6.2`), JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Internet / External Service Required**: No.

---

## 6. Folder Structure
```text
02-Java-Code-Editor/
├── config/checkstyle.xml
├── docs/ARCHITECTURE.md
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/
    │   ├── java/dev/javaprojects/codeeditor/
    │   │   ├── DocumentIO.java
    │   │   ├── EditorAlgorithms.java
    │   │   ├── EditorException.java
    │   │   ├── EditorFrame.java
    │   │   ├── EditorTab.java
    │   │   ├── FileWatcherService.java
    │   │   ├── FindEngine.java
    │   │   ├── LanguageDefinition.java
    │   │   ├── LineNumberGutter.java
    │   │   ├── Main.java
    │   │   ├── Settings.java
    │   │   ├── ThemePalette.java
    │   │   └── Tokenizer.java
    │   └── resources/
    │       ├── languages/{java,cpp,python}.json
    │       └── themes/{light,dark}.json
    └── test/java/dev/javaprojects/codeeditor/
        └── CodeEditorTest.java
```

---

## 7. Prerequisites
- **JDK 21+** (`java` and `javac`)
- Desktop display for interactive GUI editing (`--demo` verifies non-UI engines headlessly)

---

## 8. Build and Run

### Windows (PowerShell / CMD)
```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp clean verify -Pquality
java -jar target\java-code-editor-1.0.0.jar
java -jar target\java-code-editor-1.0.0.jar --demo
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/java-code-editor-1.0.0.jar
java -jar target/java-code-editor-1.0.0.jar --demo
```

---

## 9. Testing Instructions
```bash
./mvnw -B -ntp clean verify -Pquality
```
JaCoCo line coverage across core non-UI modules (`Tokenizer` `84.7%`, `EditorAlgorithms` `91.9%`, `FindEngine` `83.3%`, `DocumentIO` `83.3%`, `LanguageDefinition` `81.8%`) is `407/497` (`81.9%`), and `712/1112` (`64.0%`) across all non-`Main` classes. Tests verify multiline block comment & `"""` text block lexing, `//` masked inside string literals, incremental convergence stopping cleanly, JSON grammar error validation, regex Find/Replace counts, UTF-8 BOM + CRLF round trips, bracket matching, comment toggling, auto-indent, and Swing EDT frame/tab smoke mounting.

---

## 10. Demo Evidence
Captured from real invocations of `target\java-code-editor-1.0.0.jar`:

```text
> java -jar target\java-code-editor-1.0.0.jar --demo
Languages=3 Lines=11 Spans=13 MatchBrace=178 Bom=true Eol=CRLF Replaced=1

> java -jar target\java-code-editor-1.0.0.jar --badflag
Error: Unknown option: --badflag
(Exit code: 2)
```

---

## 11. Known Limitations & Notes
- **1 MiB Highlight Limit (`MAX_HIGHLIGHT_BYTES = 1_048_576`)**: Buffers above 1 MiB intentionally render in plain style with a status notice to preserve Swing `StyledDocument` latency.
- External `WatchService` reload dialogs, keyboard chord interactions, and multi-click Find/Replace modal workflows are structurally wired in `EditorFrame` and verified via unit + EDT frame mounting tests rather than interactive human typing tests.

---

## 12. Testing Status
- **Built**: Yes (`maven.compiler.release=21` compiled with `-Xlint:all -Werror`, zero warnings; Checkstyle + SpotBugs `-Pquality` passed with 0 findings).
- **Run**: Yes (`--demo` verifying 3 bundled languages, text-block/BOM/CRLF handling, bracket matching, and replace count; `--badflag` returning exit code `2`).
- **Tested**: 6 / 6 JUnit 5 tests passed (0 failed, 0 skipped), including EDT tabbed editor mounting & disposal.
- **Unverified**: Live interactive Find/Replace modal dialogs and manual keyboard shortcuts inside an extended human GUI editing session.
