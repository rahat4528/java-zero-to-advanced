# 04-Contact-Saver-CLI

A Java 21 console address book storing contacts in RFC-4180 CSV format with monotonically increasing IDs, phone/email validation, duplicate-phone warnings, search, edit/delete confirmation, and sorted CSV export.

---

## 1. Overview
**04-Contact-Saver-CLI** manages contact records (`id`, `name`, `phone`, optional `email`, optional `note`) persisted to `contacts.csv` (or a custom CSV path passed as `args[0]`). It implements a hand-written RFC-4180 CSV parser/encoder supporting embedded commas, quotes, and multiline notes while safely skipping and counting corrupt lines on startup.

---

## 2. Problem Statement
Naive line-splitting (`line.split(",")`) corrupts CSV records whenever a contact name or note contains commas, double quotes, or line breaks, and deleting records often causes accidental ID reuse if IDs are derived from list length.

---

## 3. Objectives
- Store contacts in RFC-4180 compliant CSV format without third-party CSV libraries.
- Enforce monotonic contact IDs that are never reused after deletion during a session and advance past the highest persisted ID on load.
- Validate phone numbers (7–15 digits allowing spaces, `+`, `-`, `()`), optional email format, and required names.
- Provide case-insensitive sorted listing, substring search across name/phone/email, edit preserving ID, delete confirmation, and sorted CSV export.

---

## 4. Features
- **Hand-Written RFC-4180 `CsvCodec`**: Handles quoted commas, doubled quotes (`""`), and newlines inside quoted fields.
- **Corrupt-Row Resilience**: Reports line numbers and count of skipped malformed rows without crashing startup.
- **Duplicate Phone Detection**: Normalizes digits (`Validators.normalizeDigits`) to warn when another contact already uses the same phone number.
- **Export & Custom Storage Path**: Pass a storage path as `args[0]` or export sorted contacts to any target CSV file.

---

## 5. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — `Contact` record, switch expressions, `Files.writeString`/`readString`.
- **Core APIs**: `java.nio.file`, `java.util.regex.Pattern`, `java.util.LinkedHashMap`, `java.util.Scanner` — standard JDK only.
- **Testing & Quality**: JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google-style Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Database Required**: No (local CSV file).
- **Internet / External Service Required**: No.

---

## 6. Folder Structure
```text
04-Contact-Saver-CLI/
├── config/checkstyle.xml
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/java/dev/javaprojects/contactsaver/
    │   ├── Contact.java
    │   ├── ContactBook.java
    │   ├── ContactValidationException.java
    │   ├── CsvCodec.java
    │   ├── Main.java
    │   └── Validators.java
    └── test/java/dev/javaprojects/contactsaver/
        └── ContactBookTest.java
```

---

## 7. Prerequisites
- **JDK 21+** (`java` and `javac`)
- Write permission in the working directory (or custom CSV path)

---

## 8. Build and Run

### Windows (PowerShell / CMD)
```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp clean verify -Pquality
java -jar target\contact-saver-cli-1.0.0.jar
# Optional custom CSV path:
java -jar target\contact-saver-cli-1.0.0.jar my-contacts.csv
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/contact-saver-cli-1.0.0.jar
```

---

## 9. Testing Instructions
```bash
./mvnw -B -ntp clean verify
```
JaCoCo line coverage across non-`Main` classes: `218/265` (`82.3%`).

---

## 10. Demo Evidence
Captured from running `java -jar target\contact-saver-cli-1.0.0.jar` in a clean temp directory (adding two contacts, listing sorted, searching `alex`, exporting `export.csv`, exiting):

```text
Loaded 0 contact(s) from C:\Users\Rahat\AppData\Local\Temp\demo4b\contacts.csv

=== Contact Saver CLI ===
1. Add contact    2. List sorted    3. Search
4. Edit by ID     5. Delete by ID   6. Export CSV
7. Exit
Choose option: Name (required): Phone (7-15 digits): Email (optional): Note (optional): Added contact #1: Alex Mercer
...
Choose option: Name (required): Phone (7-15 digits): Email (optional): Note (optional): Added contact #2: Jordan Lee
...
Choose option: ID   Name                   Phone              Email                      Note
--------------------------------------------------------------------------------------
1    Alex Mercer            +1 555-234-5678    alex@example.com           Lead engineer
2    Jordan Lee             5552345678         jordan@example.com         Duplicate phone check
...
Choose option: Search term (name/phone/email): ID   Name                   Phone              Email                      Note
--------------------------------------------------------------------------------------
1    Alex Mercer            +1 555-234-5678    alex@example.com           Lead engineer
...
Choose option: Export CSV path: Exported 2 contact(s) to C:\Users\Rahat\AppData\Local\Temp\demo4b\export.csv
...
Choose option: Goodbye.
```

Generated `export.csv`:
```csv
id,name,phone,email,note
1,Alex Mercer,+1 555-234-5678,alex@example.com,Lead engineer
2,Jordan Lee,5552345678,jordan@example.com,Duplicate phone check
```

---

## 11. Known Limitations
- Phone normalization compares digits directly (`15552345678` vs `5552345678` differ because country code `1` is counted as a digit); duplicate-phone warning triggers on exact digit matches regardless of punctuation/spaces.
- Because the CSV file stores only active rows without a separate sequence sidecar, deleting the highest-numbered ID and restarting resumes `nextId` at `max(existingId) + 1` (deleted IDs inside a session or below `maxId` are never reused).

---

## 12. Testing Status
- **Built**: Yes (`maven.compiler.release=21` compiled with `JBR-25.0.2`, `-Xlint:all -Werror`, zero warnings; Checkstyle + SpotBugs `-Pquality` passed with 0 findings).
- **Run**: Yes (interactive CLI add, list, search, export, and exit verified).
- **Tested**: 6 / 6 JUnit 5 tests passed (0 failed, 0 skipped).
- **Unverified**: None.
