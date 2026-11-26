# 07-Notes-Saver-App

A Java 21 Swing + SQLite Markdown notes organizer with sanitized `commonmark-java` HTML preview, FTS5/escaped-`LIKE` search across titles/bodies/tags, pinned note priority, soft-trash/restore, 1-second debounced autosave, safe unsaved-edits close protection, `.md`/`.txt` export, and database backup.

---

## 1. Overview
**07-Notes-Saver-App** separates SQLite persistence (`NoteRepository`), debouncing (`Debouncer` + injectable `Scheduler`), tag normalization (`TagParser`), sanitized Markdown rendering (`MarkdownRenderer`), and workflow state (`NotesModel`) from the Swing desktop interface (`NotesFrame`).

---

## 2. Problem Statement
Desktop note utilities often lose edits on abrupt window closure, flood databases with per-keystroke writes, break search when queries include SQL wildcards or FTS punctuation (`%`, `_`, `C++`), or render raw `<script>` HTML unescaped in Markdown previews.

---

## 3. Objectives
- Store notes in SQLite with `PRAGMA user_version` migrations and automatic FTS5 detection alongside an escaped `LIKE` fallback for special characters.
- Normalize comma-separated tags (`TagParser`: trimmed, empty-free, case-insensitively deduplicated).
- Coalesce rapid editor changes over a trailing 1-second idle window using `Debouncer` + injectable `Scheduler`.
- Sanitize rendered Markdown via CommonMark HTML escaping (`escapeHtml(true)`) and prevent accidental loss on window close.

---

## 4. Features
- **Search Across Title, Body & Tags**: Uses SQLite FTS5 prefix tokens for alphanumeric queries and automatically falls back to `ESCAPE '\'` parameterized `LIKE` for punctuation (`100%`, `foo_bar`, `C++`, `'quoted'`).
- **Sanitized Markdown Preview (`MarkdownRenderer`)**: Split editor and live `JEditorPane` HTML view with `<script>` and inline HTML tags escaped.
- **Trash & Restore + Pinned Sorting**: Move notes cleanly to Trash, restore or permanently purge them, and keep pinned notes sorted ahead of unpinned ones.
- **Debounced Autosave, Export & Backup**: 1-second trailing autosave, `.md`/`.txt` file export, and full SQLite database backup.

---

## 5. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — `Note` record, switch expressions, text blocks.
- **UI**: JDK Swing (`JFrame`, `JList`, `JTextArea`, `JEditorPane`, `JSplitPane`).
- **Database**: SQLite (`org.xerial:sqlite-jdbc:3.54.1.0`) — required by spec for FTS5/SQL search and local persistence.
- **Markdown**: `org.commonmark:commonmark:0.33.0` — required by spec to compile Markdown notes to HTML.
- **Packaging & Quality**: `maven-shade-plugin` (`3.6.2`), JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Internet / External Service Required**: No.

---

## 6. Folder Structure
```text
07-Notes-Saver-App/
├── config/checkstyle.xml
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/java/dev/javaprojects/notessaver/
    │   ├── Debouncer.java
    │   ├── ExecutorScheduler.java
    │   ├── Main.java
    │   ├── MarkdownRenderer.java
    │   ├── Note.java
    │   ├── NoteRepository.java
    │   ├── NotesException.java
    │   ├── NotesFrame.java
    │   ├── NotesModel.java
    │   ├── Scheduler.java
    │   └── TagParser.java
    └── test/java/dev/javaprojects/notessaver/
        └── NotesSaverTest.java
```

---

## 7. Prerequisites
- **JDK 21+** (`java` and `javac`)
- Desktop display (`GraphicsEnvironment.isHeadless() == false`) for Swing UI (`--snapshot` supports CLI verification)

---

## 8. Build and Run

### Windows (PowerShell / CMD)
```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp clean verify -Pquality
java -jar target\notes-saver-app-1.0.0.jar
java -jar target\notes-saver-app-1.0.0.jar --snapshot
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/notes-saver-app-1.0.0.jar
java -jar target/notes-saver-app-1.0.0.jar --snapshot
```

---

## 9. Testing Instructions
```bash
./mvnw -B -ntp clean verify -Pquality
```
JaCoCo line coverage across core logic/model/repository classes (excluding Swing UI & `Main`) is `338/416` lines (`81.3%`; `492/696`, `70.7%` across all non-`Main` classes). Tests verify tag deduplication, CRUD, pinned ordering, trash/restore, special-character FTS/LIKE search, database backup, `.md` export, fake-scheduler debouncing (two rapid edits triggering one save), unsaved-close guards, `<script>` escaping, and an EDT `NotesFrame` UI smoke test.

---

## 10. Demo Evidence
Captured from real invocations of `target\notes-saver-app-1.0.0.jar`:

```text
> java -jar target\notes-saver-app-1.0.0.jar --snapshot
Notes Snapshot -> FTS5=true | Active=1 | Tags=Java, SQLite, architecture | SafeHtmlEscaped=true

> java -jar target\notes-saver-app-1.0.0.jar --help
Usage: notes-saver [--db notes.db] [--snapshot]

> java -jar target\notes-saver-app-1.0.0.jar --bogus
Unknown option: --bogus
(Exit code: 1)
```

---

## 11. Known Limitations
- Passing `--enable-native-access=ALL-UNNAMED` suppresses the `sqlite-jdbc` native access notice on JDK 22+.
- Interactive modal prompts (`New Note`, `JFileChooser` export/backup, close Save/Discard dialog) are tested logically via `NotesModel` and `NoteRepository` rather than GUI robot automation.

---

## 12. Testing Status
- **Built**: Yes (`maven.compiler.release=21` compiled with `JBR-25.0.2`, `-Xlint:all -Werror`, zero warnings; Checkstyle + SpotBugs `-Pquality` passed with 0 findings).
- **Run**: Yes (`--snapshot` FTS5 + HTML escape check, `--help`, `--bogus` CLI check, and EDT `NotesFrame` UI smoke test).
- **Tested**: 3 / 3 JUnit 5 tests passed (0 failed, 0 skipped).
- **Unverified**: Manual interactive typing/dialog clicks in the live desktop window beyond the EDT smoke test.
