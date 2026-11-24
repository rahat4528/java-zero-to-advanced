# 06-Library-Manager-CLI

A Java 21 console library circulation system persisting books, members, and loans across CSV repositories with loan caps, duplicate checks, ISBN-10/13 validation, and overdue fine computation.

---

## 1. Overview
**06-Library-Manager-CLI** manages a local library catalog (`books.csv`), member directory (`members.csv`), and circulation log (`loans.csv`). Using `java.time.LocalDate` and an injected `java.time.Clock`, it enforces 14-day loan periods, a maximum of 3 active loans per member, zero-copy blocking, duplicate-loan blocking, and late-return fines of `5` units per overdue day.

---

## 2. Problem Statement
Tracking library inventory and circulation manually leads to over-issuing unavailable titles, inconsistent due-date math across month boundaries and leap years, missed duplicate active loans, and inaccurate late fine calculations.

---

## 3. Objectives
- Validate ISBN-10 (including trailing `X`) and ISBN-13 checksums via `IsbnValidator`.
- Enforce circulation invariants: max 3 active loans per member, reject issuing with 0 available copies, and reject issuing the same book twice concurrently to the same member.
- Compute 14-day due dates cleanly across month and leap-year boundaries using `LocalDate` and an injected `Clock`.
- Charge `5` units per late day upon return and update available copy counts atomically in memory + CSV repositories.
- Support search by title/author/ISBN, overdue loan listing, and member loan history.

---

## 4. Features
- **CSV Repositories**: Separate `BookRepository`, `MemberRepository`, and `LoanRepository` backed by RFC-4180 CSV line serialization.
- **Deterministic Clock Injection**: Allows unit tests to advance across month/leap-year boundaries and simulate overdue returns.
- **Full Circulation Workflow**: Add books, register members, issue, return, search, list overdue loans, and inspect per-member loans.

---

## 5. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — `Book`, `Member`, and `Loan` records with compact invariant validation.
- **Core APIs**: `java.time.Clock`, `java.time.LocalDate`, `java.time.temporal.ChronoUnit`, `java.nio.file.Files`, `java.util.Scanner` — standard JDK only.
- **Testing & Quality**: JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google-style Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Database Required**: No (local CSV files).
- **Internet / External Service Required**: No.

---

## 6. Folder Structure
```text
06-Library-Manager-CLI/
├── config/checkstyle.xml
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/java/dev/javaprojects/library/
    │   ├── Book.java
    │   ├── BookRepository.java
    │   ├── CsvLineCodec.java
    │   ├── IsbnValidator.java
    │   ├── Library.java
    │   ├── LibraryException.java
    │   ├── Loan.java
    │   ├── LoanRepository.java
    │   ├── Main.java
    │   └── Member.java
    │   └── MemberRepository.java
    └── test/java/dev/javaprojects/library/
        └── LibraryTest.java
```

---

## 7. Prerequisites
- **JDK 21+** (`java` and `javac`)
- Write permission in the working directory (or custom directory passed as `args[0]`)

---

## 8. Build and Run

### Windows (PowerShell / CMD)
```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp clean verify -Pquality
java -jar target\library-manager-cli-1.0.0.jar
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/library-manager-cli-1.0.0.jar
```

---

## 9. Testing Instructions
```bash
./mvnw -B -ntp clean verify
```
JaCoCo coverage across non-`Main` domain/repository classes: `326/351` lines (`92.9%`).

---

## 10. Demo Evidence
Captured from executing `java -jar target\library-manager-cli-1.0.0.jar` (adding *Effective Java*, registering Alex Mercer, issuing, searching by author `bloch`, viewing member loans, returning, and exiting):

```text
=== Library Manager CLI ===
...
Choose option: Title: Author: ISBN-10 or ISBN-13: Total copies: Added Book #1: Effective Java
...
Choose option: Member name: Registered Member #1: Alex Mercer
...
Choose option: Book ID: Member ID: Issued Loan #1 | Due date: 2026-12-09
...
Choose option: Search (title/author/ISBN): ID   Title                        Author               ISBN           Avail/Total
----------------------------------------------------------------------------------
1    Effective Java               Joshua Bloch         9780134685991  0/1
...
Choose option: Member ID: --- Loans for Member #1 ---
Loan #1 | Book #1 | Member #1 | Issued 2026-11-25 | ACTIVE (due 2026-12-09) | Fine: 0
...
Choose option: Loan ID: Returned Loan #1 | Late fine: 0
...
Choose option: Goodbye.
```

---

## 11. Known Limitations
- Multi-line fields containing embedded newlines are not supported by the single-line CSV reader (`BookRepository`, `MemberRepository`, `LoanRepository` assume one record per line).
- Persistence rewrites the CSV files on mutations rather than appending to a transactional WAL.

---

## 12. Testing Status
- **Built**: Yes (`maven.compiler.release=21` compiled with `JBR-25.0.2`, `-Xlint:all -Werror`, zero warnings; Checkstyle + SpotBugs `-Pquality` passed with 0 findings).
- **Run**: Yes (interactive CLI circulation lifecycle verified end to end).
- **Tested**: 5 / 5 JUnit 5 tests passed (0 failed, 0 skipped).
- **Unverified**: None.
