# 19-Email-Format-Validator

A Java 21 CLI email syntax validator combining a strict hand-written state-checked parser (with machine-readable reason codes) and a regex comparison mode (`--regex` / `--diff`), plus batch auditing.

---

## 1. Overview
**19-Email-Format-Validator** implements RFC-inspired email syntax validation manually in `EmailValidator.validateHandWritten` (checking whitespace, `@` count, local length `<= 64`, dots, domain labels `1–63`, hyphen placement, TLD letters `>= 2`, and total length `<= 254`) alongside `validateRegex`, returning structured `ReasonCode` diagnostics. `BatchEmailAuditor` summarizes batch files and highlights parser-vs-regex disagreements.

> [!NOTE]
> Valid syntax does **not** verify domain DNS MX records or guarantee a deliverable mailbox. Quoted local parts (e.g. `"quoted"@example.com`) and IP-literal domains (e.g. `user@[192.168.1.1]`) are intentionally unsupported and reported with explicit reason codes.

---

## 2. Problem Statement
Opaque regexes answer only `true` or `false`, silently accept subtle RFC syntax defects (such as consecutive dots or leading hyphens in domain labels), and provide no actionable feedback to the user on why an address failed.

---

## 3. Objectives
- Validate email addresses step by step with explicit `ReasonCode` enums and descriptive error messages.
- Enforce local-part, domain-label, TLD, and `254`-character total length limits cleanly without regex backtracking risks.
- Compare the hand-written parser against a standard `java.util.regex` check via `--regex` and `--diff`.
- Support interactive line checking and batch auditing (`--batch <file>`) with summary counts.

---

## 4. Features
- **Hand-Written Parser & `ReasonCode` Diagnostics**: Pinpoints empty input, whitespace, missing/multiple `@`, over-long local/domain/total strings, leading/trailing/consecutive dots, invalid characters, hyphens on label edges, short/numeric TLDs, unsupported quoted locals, and unsupported IP literals.
- **`--regex` & `--diff` Modes**: Compares the hand-written validator with `Pattern`-based regex matching and prints disagreements.
- **`--batch <file>` Auditing**: Ignores comments (`#`) and blank lines, inspects every address, and prints a summary (`total`, `valid`, `invalid`, `disagreements`).

---

## 5. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — `ValidationResult`, `Entry`, and `AuditSummary` records.
- **Core APIs**: `java.util.regex.Pattern`, `java.nio.file.Files`, `java.util.Scanner` — standard JDK only.
- **Testing & Quality**: JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google-style Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Database Required**: No.
- **Internet / External Service Required**: No.

---

## 6. Folder Structure
```text
19-Email-Format-Validator/
├── config/checkstyle.xml
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/java/dev/javaprojects/emailvalidator/
    │   ├── BatchEmailAuditor.java
    │   ├── EmailValidator.java
    │   ├── Main.java
    │   ├── ReasonCode.java
    │   └── ValidationResult.java
    └── test/java/dev/javaprojects/emailvalidator/
        └── EmailValidatorTest.java
```

---

## 7. Prerequisites
- **JDK 21+** (`java` and `javac`)
- No database or external network required

---

## 8. Build and Run

### Windows (PowerShell / CMD)
```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp clean verify -Pquality
java -jar target\email-format-validator-1.0.0.jar
java -jar target\email-format-validator-1.0.0.jar --diff --batch emails.txt
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/email-format-validator-1.0.0.jar
java -jar target/email-format-validator-1.0.0.jar --diff --batch emails.txt
```

---

## 9. Testing Instructions
```bash
./mvnw -B -ntp clean verify -Pquality
```
JaCoCo line coverage across all non-`Main` classes: `134/135` lines (`99.3%`).

---

## 10. Demo Evidence
Captured from running `java -jar target\email-format-validator-1.0.0.jar --diff --batch emails.txt` across 5 sample lines (`alex.mercer@example.com`, `user+tag@sub.example.org`, `a..b@example.com`, `user@-bad.com`, `"quoted"@example.com`):

```text
Line 3 DIFF "a..b@example.com" -> parser=false (CONSECUTIVE_DOTS_LOCAL) | regex=true
Line 4 DIFF "user@-bad.com" -> parser=false (LEADING_HYPHEN_LABEL) | regex=true
Summary: total=5, valid(parser)=2, invalid(parser)=3, disagreements=2
```

---

## 11. Known Limitations
- Syntax checking does not check DNS MX records or SMTP mailbox existence.
- Quoted local parts (RFC 5322 quoted strings), comments, and IP-literal domains are explicitly rejected rather than accepted.
- Domain validation accepts ASCII hostname characters (`a-z`, `A-Z`, `0-9`, `-`) and does not convert Punycode/IDNA labels.

---

## 12. Testing Status
- **Built**: Yes (`maven.compiler.release=21` compiled with `JBR-25.0.2`, `-Xlint:all -Werror`, zero warnings; Checkstyle + SpotBugs `-Pquality` passed with 0 findings).
- **Run**: Yes (`--diff --batch` verified strict hand-written rejections where simple regex permissively returns `true`).
- **Tested**: 2 / 2 JUnit 5 test methods passed (0 failed, 0 skipped; 40+ table-driven address cases + batch/diff verification).
- **Unverified**: None.
