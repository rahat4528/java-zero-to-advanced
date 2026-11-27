# Architecture — 02-Java-Code-Editor

## 1. Overview & Goals
**02-Java-Code-Editor** is a Java 21 tabbed desktop code editor built cleanly around pure non-Swing text engines (`LanguageDefinition`, `Tokenizer`, `FindEngine`, `DocumentIO`, `Settings`) feeding a responsive Swing `JTabbedPane` UI with gutter line numbers, themeable syntax coloring, external file change alerts, and incremental re-highlighting.

---

## 2. Components

| Component | Package / Class | Responsibility |
| --- | --- | --- |
| **Language Schema** | `LanguageDefinition` | Loads & validates JSON language specs (`java.json`, `cpp.json`, `python.json`) checking required delimiters, keyword lists, and regex compilability. |
| **Incremental Lexer** | `Tokenizer` | Pure line-state machine producing typed token spans (`KEYWORD`, `TYPE`, `STRING`, `TEXT_BLOCK`, `COMMENT`, `NUMBER`, `OPERATOR`, `PLAIN`) and tracking `LineState` across multiline block comments and Java text blocks. |
| **Search & Replace** | `FindEngine` | Pure text/regex finder & replacer supporting case sensitivity, whole-word (`\b`) matching, regex validation, and batch replace-all counts. |
| **Document I/O** | `DocumentIO` | Reads/writes UTF-8 text preserving detected UTF-8 BOM presence and `CRLF` vs `LF` line endings cleanly without normalization corruption. |
| **Bracket & Indentation** | `EditorAlgorithms` | Pure Java matching-bracket scanner (`()`, `[]`, `{}`) skipping strings/comments, line auto-indent calculation, and `Ctrl+/` comment toggling. |
| **Settings & Themes** | `Settings`, `ThemePalette` | Persists recent files, open tabs, active theme (`light`/`dark`), and font size in JSON; loads color palettes from `themes/*.json`. |
| **External Watcher** | `FileWatcherService` | Background daemon `WatchService` monitor detecting external disk updates to open buffers and prompting users on the EDT cleanly. |
| **UI Layer** | `EditorFrame`, `EditorTab`, `LineNumberGutter` | Thin Swing presentation: `JTabbedPane`, row-header line gutter, current-line highlight, Find/Replace dialog, Go-to-Line, `UndoManager`, font zoom, and dirty-tab close prompts. |

---

## 3. Data Flow
```text
  Disk File ─▶ DocumentIO (BOM + CRLF/LF detect) ─▶ Tab Buffer (LF normalized in JTextPane)
                                                         │
                                         DocumentListener (edit at line L)
                                                         ▼
  LanguageDefinition (JSON) ──▶ Tokenizer.rehighlightFromLine(L, storedLineStates)
                                    │   [stops as soon as LineState converges!]
                                    ▼
                          Apply AttributeSet spans (only when file <= 1 MiB)
```

---

## 4. Highlighting File-Size Cap & Incremental Strategy
- Files exceeding **`1 MiB` (`1,048,576` bytes)** open in plain unhighlighted mode with a status bar notice so EDT layout and `StyledDocument` styling remain instant even on large logs or generated sources.
- Below `1 MiB`, `Tokenizer` maintains a per-line end state (`NORMAL`, `IN_BLOCK_COMMENT`, `IN_TEXT_BLOCK`). Editing line `L` re-lexes forward only until line `k`'s resulting end state equals its previous cached end state, avoiding full-document re-scans on keystrokes inside large files.

---

## 5. Threading Model
- All Swing models (`StyledDocument`, `JTextPane`, `JTabbedPane`, `UndoManager`) mutate strictly on the Event Dispatch Thread (EDT).
- Highlighting updates apply via batched `SwingUtilities.invokeLater` outside `DocumentFilter`/mutation callbacks to avoid Swing `AbstractDocument` write-lock conflicts.
- `FileWatcherService` runs a dedicated named daemon thread (`editor-watch-service`) registering open parent directories via `WatchService`, dispatching conflict/reload notifications cleanly back to the EDT, and terminating cleanly via `close()`.

---

## 6. Error Handling Strategy
- Domain errors (`EditorException`) cover invalid language JSON schemas, invalid find regex patterns, unreadable/unwritable paths, and out-of-range line numbers.
- Invalid regex inputs show inline status/dialog feedback without crashing active tabs or losing edits.
- Unsaved tabs trigger explicit Save / Discard / Cancel prompts before closing tabs or the window.

---

## 7. Security & Limitations
- Syntax regexes are limited to number matching and simple token classes (comments, strings, keywords use deterministic character scanning rather than backtracking regexes), avoiding catastrophic regex backtracking (ReDoS).
- External change detection compares canonical paths and file modified timestamps cleanly; merging conflicting simultaneous edits from external tools requires manual reload choice rather than 3-way merge.
