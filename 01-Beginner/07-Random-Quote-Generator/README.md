# 07-Random-Quote-Generator

A Java 21 console quote browser using a shuffle-bag algorithm (zero repeats per cycle), category counts, validated quote appending, and deterministic `--seed` reproducibility.

---

## 1. Overview
**07-Random-Quote-Generator** loads pipe-delimited quotes (`category|author|text` with `#` comments) from `quotes.txt` (shipping 45 original quotes across 6 categories), guarantees every quote is shown once before any repeat via `ShuffleBag<T>`, filters by category, and appends newly validated quotes to disk.

---

## 2. Problem Statement
Naive `random.nextInt(size)` quote selectors repeatedly emit popular lines while neglecting others, fail to isolate RNG seeds for reproducible tests, and lack duplicate or malformed-line checks when appending user quotes.

---

## 3. Objectives
- Load `quotes.txt` (`category|author|text`), ignore `#` comments, and report malformed line warnings cleanly.
- Guarantee "no repeats until all shown" across both all-quotes and per-category draws using `ShuffleBag<T>`.
- List categories alongside exact counts and display clear messages for unknown categories.
- Validate and append new quotes to disk while rejecting duplicates.
- Support `--seed N` for deterministic quote sequences.

---

## 4. Features
- **Generic `ShuffleBag<T>`**: Shuffles once per cycle using an injected `Random` and emits every element exactly once before refilling.
- **45 Bundled Original Quotes**: Covers `Learning`, `Engineering`, `Focus`, `Resilience`, `Craft`, and `Collaboration` (all attributed to `Anonymous`).
- **Append & Duplicate Guard**: Normalizes text case-insensitively to prevent duplicate entries.
- **Resilient File Loading**: Empty or missing files initialize gracefully without crashing.

---

## 5. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — `Quote` record, switch expressions, `Files.writeString`.
- **Core APIs**: `java.util.Random`, `java.util.Collections.shuffle`, `java.nio.file.Files`, `java.util.Scanner` — standard JDK only.
- **Testing & Quality**: JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google-style Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Database Required**: No (local `quotes.txt`).
- **Internet / External Service Required**: No.

---

## 6. Folder Structure
```text
07-Random-Quote-Generator/
├── config/checkstyle.xml
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/
    │   ├── java/dev/javaprojects/quotes/
    │   │   ├── Main.java
    │   │   ├── Quote.java
    │   │   ├── QuoteException.java
    │   │   ├── QuoteRepository.java
    │   │   └── ShuffleBag.java
    │   └── resources/
    │       └── quotes.txt
    └── test/java/dev/javaprojects/quotes/
        └── QuoteGeneratorTest.java
```

---

## 7. Prerequisites
- **JDK 21+** (`java` and `javac`)
- Write permission for `quotes.txt` when adding new quotes

---

## 8. Build and Run

### Windows (PowerShell / CMD)
```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp clean verify -Pquality
java -jar target\random-quote-generator-1.0.0.jar --seed 42
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/random-quote-generator-1.0.0.jar --seed 42
```

---

## 9. Testing Instructions
```bash
./mvnw -B -ntp clean verify
```
JaCoCo coverage across non-`Main` classes: `105/118` lines (`89.0%`).

---

## 10. Demo Evidence
Captured from executing `java -jar target\random-quote-generator-1.0.0.jar --seed 42 --file quotes.txt`:

```text
=== Random Quote Generator ===
Loaded 45 quote(s) from C:\Users\Rahat\AppData\Local\Temp\demo7c\quotes.txt (seed=42)

=== Random Quote Generator ===
1. Random quote (no repeats until cycle finishes)
2. Random quote by category
3. List categories with counts
4. Add a new quote
5. Exit
Choose option: --- Categories ---
Craft              (8)
Collaboration      (4)
Engineering        (9)
Focus              (8)
Resilience         (8)
Learning           (8)

Choose option:
"Keep side effects at the boundary and pure transformations at the center." - Anonymous [Craft]

Choose option: Enter category:
"Say no to low-value urgency so important craftsmanship has room to breathe." - Anonymous [Focus]

Choose option: Enter category: Unknown or empty category: 'NoSuchCat'

Choose option: Category: Author [Anonymous]: Quote text: Added: "Simplicity scales better than cleverness." - Anonymous [Craft]

Choose option: Goodbye.
```

---

## 11. Known Limitations
- Adding a quote resets the in-memory `allBag` and that category's bag so the newly appended quote enters rotation immediately.
- Multi-line quote texts are normalized to single spaces to preserve pipe-delimited line formatting.

---

## 12. Testing Status
- **Built**: Yes (`maven.compiler.release=21` compiled with `JBR-25.0.2`, `-Xlint:all -Werror`, zero warnings; Checkstyle + SpotBugs `-Pquality` passed with 0 findings).
- **Run**: Yes (`--seed 42` demo covering category counts, random draw, category filter, unknown category, and adding a quote verified).
- **Tested**: 5 / 5 JUnit 5 tests passed (0 failed, 0 skipped).
- **Unverified**: None.
