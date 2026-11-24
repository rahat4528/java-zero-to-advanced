# 01-Grade-Calculator

A Java 21 console application for computing subject percentages, letter grades, grade points, credit-weighted GPA, and pass/fail academic reports.

---

## 1. Overview
**01-Grade-Calculator** reads a student's name and between 1 and 20 subject entries (title, marks obtained, maximum marks defaulting to `100`, and credit weight defaulting to `1`), computes per-subject percentages rounded half-up to 2 decimal places before grade lookup, assigns letter grades and grade points from a configurable grade table, and generates an aligned tabular report with optional file export (`report_<name>.txt`).

---

## 2. Problem Statement
Manual GPA and report-card computation frequently introduces rounding discrepancies, inconsistent credit weighting, and missed progression rules where a student achieves a passing aggregate percentage despite failing an individual subject below the minimum competence threshold.

---

## 3. Objectives
- Support 1–20 subjects with custom max marks (default `100`) and credits (default `1`).
- Round each subject percentage to 2 decimals (`RoundingMode.HALF_UP`) prior to grade lookup.
- Enforce the default 10-tier scale (`80+ A+ 4.0`, `75 A 3.75`, `70 A- 3.5`, `65 B+ 3.25`, `60 B 3.0`, `55 B- 2.75`, `50 C+ 2.5`, `45 C 2.25`, `40 D 2.0`, `<40 F 0.0`) via a configurable `GradeTable`.
- Mark the overall result `FAIL` whenever any subject scores below `40.00%`, regardless of average.
- Validate and re-prompt robustly on bad console input using line-based `Scanner.nextLine()` parsing.

---

## 4. Features
- **Configurable Grade Lookup**: `GradeTable` accepts custom `GradeRule` lists sorted descending by minimum percentage.
- **Exact Decimal Percentage & GPA Math**: Uses `BigDecimal` with `RoundingMode.HALF_UP` to avoid floating-point drift.
- **Fail-on-Single-Sub-40% Rule**: Guaranteed `FAIL` verdict if any single subject percentage is below `40.00%`.
- **Safe Report Export**: Sanitizes student names before saving `report_<name>.txt` in UTF-8.
- **Defensive Line-Based Input**: Rejects non-numeric entries, empty names, out-of-range counts, and marks exceeding maximum marks.

---

## 5. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — records (`Subject`, `GradeRule`, `SubjectResult`, `ReportSummary`) and strict `-Xlint:all` compilation.
- **Core APIs**: `java.math.BigDecimal`, `java.math.RoundingMode`, `java.nio.file.Files`, `java.util.Scanner` — standard JDK only, zero runtime dependencies.
- **Testing & Coverage**: JUnit 5 (`5.14.4`) + JaCoCo (`0.8.16`); Google-style Checkstyle (`14.4.0`) and SpotBugs (`4.10.5`) via `-Pquality`.
- **Database Required**: No.
- **Internet / External Service Required**: No.

---

## 6. Folder Structure
```text
01-Grade-Calculator/
├── config/checkstyle.xml
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/java/dev/javaprojects/gradecalculator/
    │   ├── GradeCalculator.java
    │   ├── GradeRule.java
    │   ├── GradeTable.java
    │   ├── InputHelper.java
    │   ├── InvalidGradeInputException.java
    │   ├── Main.java
    │   ├── ReportSummary.java
    │   ├── Subject.java
    │   └── SubjectResult.java
    └── test/java/dev/javaprojects/gradecalculator/
        └── GradeCalculatorTest.java
```

---

## 7. Prerequisites
- **JDK 21+** (`java` and `javac`, not JRE-only)
- No external libraries, databases, or network services required

---

## 8. Build and Run

### Windows (PowerShell / CMD)
```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp clean verify -Pquality
java -jar target\grade-calculator-1.0.0.jar
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/grade-calculator-1.0.0.jar
```

---

## 9. Testing Instructions
```bash
./mvnw -B -ntp clean verify
```
Coverage reports are generated at `target/site/jacoco/index.html` (`155/168` covered lines on logic classes; `195/264` total across all classes including `Main`).

---

## 10. Demo Evidence
Captured from a real execution of `java -jar target\grade-calculator-1.0.0.jar` with invalid-input recovery (non-numeric subject count `"abc"`, blank max marks defaulting to `100`, marks `110` exceeding `100`) and report export:

```text
=== Student Grade Calculator ===
Enter student name: Enter number of subjects (1-20): Invalid whole number. Please enter digits only.
Enter number of subjects (1-20):
--- Subject 1 of 3 ---
Subject name: Max marks [default 100]: Marks obtained (0-100.0): Credit [default 1]:
--- Subject 2 of 3 ---
Subject name: Max marks [default 100]: Marks obtained (0-50.0): Credit [default 1]:
--- Subject 3 of 3 ---
Subject name: Max marks [default 100]: Marks obtained (0-100.0): Value must be between 0.00 and 100.00.
Marks obtained (0-100.0): Credit [default 1]:
============================================================================
                           STUDENT GRADE REPORT
============================================================================
Student Name: Alex Mercer
----------------------------------------------------------------------------
Subject                   Marks      Max   Credit    Pct(%)   Grade   Point
----------------------------------------------------------------------------
Mathematics               88.00   100.00     4.00     88.00      A+    4.00
Physics                   37.00    50.00     3.00     74.00      A-    3.50
Software Engineering      95.00   100.00     4.00     95.00      A+    4.00
----------------------------------------------------------------------------
Total Marks Obtained : 220.00 / 250.00
Overall Percentage   : 88.00%
Weighted GPA         : 3.86 / 4.00
Final Result         : PASS
============================================================================
Save report to file? (y/n): Saved report to: C:\Users\Rahat\AppData\Local\Temp\demo1b\report_Alex_Mercer.txt
```

Empty stdin EOF error handling check: exits non-zero (`EXIT=1`) with `Input error: Unexpected end of input`.

---

## 11. Known Limitations
- Subject titles wider than 22 characters are truncated with `...` in the 76-column console table.
- Grade scale customization is exposed programmatically via `GradeTable(List<GradeRule>)`; the interactive CLI uses the default 10-tier university scale.

---

## 12. Testing Status
- **Built**: Yes (`maven.compiler.release=21` compiled with `JBR-25.0.2`, `-Xlint:all -Werror`, zero warnings; Checkstyle + SpotBugs `-Pquality` passed with 0 findings).
- **Run**: Yes (interactive CLI demo with invalid input recovery + EOF error handling verified).
- **Tested**: 10 / 10 JUnit 5 tests passed (0 failed, 0 skipped).
- **Unverified**: None.
