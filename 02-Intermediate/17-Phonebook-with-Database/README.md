# 17-Phonebook-with-Database

A Java 21 SQLite-backed contact manager supporting multiple labeled phone numbers and emails per contact, groups, favorites, international/local phone normalization, digits-normalized search, duplicate detection & merging, RFC 2426 vCard 3.0 and CSV import/export, soft-delete undo, paginated sorting, v1->v2 schema migrations, interactive CLI menu, and `--cmd` scripting mode.

---

## 1. Overview
**17-Phonebook-with-Database** separates SQLite connection management and `PRAGMA user_version` migrations (`Database`), normalized transactional CRUD & bulk loading (`ContactRepository`), canonical phone formatting (`PhoneNormalizer`), RFC 2426/RFC 4180 serializers (`VCardCodec`, `CsvCodec`), and CLI scripting/menu dispatch (`Menu`, `Main`).

---

## 2. Problem Statement
Basic address books fail on formatted phone numbers (`(212) 555-0144` vs `+12125550144`), leave duplicate entries fragmented across partial imports, corrupt semicolons/commas/UTF-8 in vCard files, lose data on accidental delete, and stall when importing thousands of contacts row-by-row in autocommit mode.

---

## 3. Objectives
- Manage `contacts`, `phones`, `emails`, `groups`, and `contact_groups` in SQLite with foreign keys (`ON DELETE CASCADE`), WAL journal mode, and explicit transactions (`Database`).
- Execute genuine `v1 -> v2` `PRAGMA user_version` schema migrations adding `nickname`, `updated_at`, and lookup indexes while preserving v1 contacts.
- Normalize international (`+`, `00`) and local numbers into canonical keys for fast digits search and duplicate merging (`mergeContacts` keeps all distinct phones, emails, and groups).
- Implement full RFC 2426 vCard 3.0 75-character line folding/unfolding, delimiter escaping, UTF-8 handling, CSV batch import, paginated sorting, soft-delete undo, and `--cmd` scripting.

---

## 4. Features
- **Batched Single-Transaction Imports (`importBatch`)**: Reuses prepared statements inside one SQLite transaction to ingest 10,000+ contacts rapidly.
- **Duplicate Detection & Merge**: Groups active contacts sharing normalized numbers (`findDuplicateClusters`) and merges attributes without losing secondary phones/emails/groups.
- **vCard 3.0 & CSV Round-Trip (`VCardCodec`, `CsvCodec`)**: Handles UTF-8 accented characters, multiline notes, commas, semicolons, and 75-character continuation lines.
- **Safe Queries & Soft-Delete Undo**: Uses parameterized `LIKE ... ESCAPE '\'` queries immune to SQL injection and provides reversible `softDelete` / `undoLastDelete`.

---

## 5. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — immutable records (`Contact`, `Draft`, `LabeledValue`), switch expressions, text blocks.
- **Database**: `org.xerial:sqlite-jdbc:3.54.1.0` — embedded relational storage with `PRAGMA user_version` migrator (`v2`).
- **Packaging & Quality**: `maven-shade-plugin` (`3.6.2`), JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Internet / External Service Required**: No.

---

## 6. Folder Structure
```text
17-Phonebook-with-Database/
├── config/checkstyle.xml
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/java/dev/javaprojects/phonebook/
    │   ├── Contact.java
    │   ├── ContactRepository.java
    │   ├── CsvCodec.java
    │   ├── Database.java
    │   ├── Main.java
    │   ├── Menu.java
    │   ├── PhoneNormalizer.java
    │   ├── PhonebookException.java
    │   └── VCardCodec.java
    └── test/java/dev/javaprojects/phonebook/
        └── PhonebookTest.java
```

---

## 7. Prerequisites
- **JDK 21+** (`java` and `javac`)
- No external database server required

---

## 8. Build and Run

### Windows (PowerShell / CMD)
```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp clean verify -Pquality
java -jar target\phonebook-database-1.0.0.jar --demo
java -jar target\phonebook-database-1.0.0.jar --cmd "search 555"
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/phonebook-database-1.0.0.jar --demo
java -jar target/phonebook-database-1.0.0.jar --cmd "search 555"
```

---

## 9. Testing Instructions
```bash
./mvnw -B -ntp clean verify -Pquality
```
JaCoCo line coverage across all non-`Main` classes is `730/979` (`74.6%`), with `VCardCodec` at `94.1%` (`159/169`), `PhoneNormalizer` at `90.6%` (`29/32`), `CsvCodec` at `85.5%` (`94/110`), and `ContactRepository` at `83.3%` (`325/390`). Tests verify international/local phone normalization, vCard 3.0 UTF-8/delimiter/folding round trips, duplicate merge preserving all unique numbers, soft-delete undo, paginated favorite sorting, literal SQL-injection resistance, v1->v2 schema migration, CSV round trips, and 10,000-contact single-transaction batch insertion.

---

## 10. Demo Evidence
Captured from real invocations of `target\phonebook-database-1.0.0.jar`:

```text
> java -jar target\phonebook-database-1.0.0.jar --demo
Created contact #1: Alice Carter [+15551234567]
Created contact #2: Alice C. [+15551234567]
Duplicate clusters found: 1
  Cluster: #1 Alice Carter <-> #2 Alice C.
Merged into #1 (Alice Carter), phones=1
#1 [ ] Alice Carter | (555) 123-4567 | company=Acme | groups=[Friends, Work]
SchemaVersion=2 ActiveContacts=1

> java -jar target\phonebook-database-1.0.0.jar --cmd "badcommand"
Error: Unknown --cmd command: badcommand
(Exit code: 2)
```

---

## 11. Known Limitations & Design Notes
- Normalized search assumes formatted digits match local/E.164 normalization under `--country` (default `"1"`).
- Default persistence file is `~/.phonebook-app/phonebook.db` unless overridden with `--db <path>`.

---

## 12. Testing Status
- **Built**: Yes (`maven.compiler.release=21` compiled with `-Xlint:all -Werror`, zero warnings; Checkstyle + SpotBugs `-Pquality` passed with 0 findings).
- **Run**: Yes (`--demo` add/duplicate/merge/search flow + `--cmd "badcommand"` returning exit code `2`).
- **Tested**: 6 / 6 JUnit 5 tests passed (0 failed, 0 skipped), including 10,000-contact batch import and live `v1 -> v2` schema upgrade.
- **Unverified**: Long interactive terminal REPL typing sessions beyond `--cmd` and `Menu.executeCommand` tests.
