# 09-Bill-Splitter

A Java 21 console bill splitter using `long` cent arithmetic, `BigDecimal` percentage calculation, equal/weighted/itemized splitting, and deterministic largest-remainder cent distribution.

---

## 1. Overview
**09-Bill-Splitter** parses currency subtotals as decimal text (max 2 decimal places) into an immutable `Money(long cents)` record, computes tax and tip (0–100% applied to subtotal), splits bills across 1–50 participants in equal, weighted, or itemized modes, distributes leftover cents deterministically via the largest-remainder method, and prints a formatted per-person breakdown proving `sum == grandTotal`.

---

## 2. Problem Statement
Representing money with binary `double` values introduces penny rounding discrepancies where individual shares either over-collect or fall short of the restaurant grand total by several cents.

---

## 3. Objectives
- Parse currency inputs via `BigDecimal` enforcing non-negative values and at most 2 decimal places (`10.123` and `10.100` rejected).
- Store all monetary quantities strictly in `long` minor units (`Money` record).
- Support equal splits (`100.00 / 3 -> 33.34, 33.33, 33.33`), weighted shares (`1:2:3`), and itemized shared-dish assignments.
- Allocate remainder cents deterministically via largest remainder and verify the final sum invariant.

---

## 4. Features
- **Strict `Money` Record**: Prevents `double` floating-point drift and rejects negative or 3+ decimal inputs.
- **Three Split Modes**: Equal, weighted shares, and itemized assignments across 1–50 people.
- **Exact Largest-Remainder Allocation**: Compares exact rational remainders (`numerator % weightSum`) with deterministic lowest-index tie-breaking.
- **1,000-Case Property Test**: Verifies across random participant counts, cents, tax/tip rates, and weights that shares always sum to the exact grand total.

---

## 5. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — `Money`, `BillItem`, `Totals`, `PersonShare`, `SplitReport` records and switch expressions.
- **Core APIs**: `java.math.BigDecimal`, `java.math.RoundingMode`, `java.util.Scanner` — standard JDK only.
- **Testing & Quality**: JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google-style Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Database Required**: No.
- **Internet / External Service Required**: No.

---

## 6. Folder Structure
```text
09-Bill-Splitter/
├── config/checkstyle.xml
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/java/dev/javaprojects/billsplitter/
    │   ├── Bill.java
    │   ├── BillItem.java
    │   ├── BillValidationException.java
    │   ├── Main.java
    │   └── Money.java
    └── test/java/dev/javaprojects/billsplitter/
        └── BillSplitterTest.java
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
java -jar target\bill-splitter-1.0.0.jar
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/bill-splitter-1.0.0.jar
```

---

## 9. Testing Instructions
```bash
./mvnw -B -ntp clean verify
```
JaCoCo coverage across non-`Main` logic classes: `210/232` lines (`90.5%`).

---

## 10. Demo Evidence
Captured from executing `java -jar target\bill-splitter-1.0.0.jar` (3 participants, 8% tax, 15% tip, weighted shares `1:2:3` on `$100.00` subtotal):

```text
=== Bill Splitter ===
Number of people (1-50): Name for person 1 [Person 1]: Name for person 2 [Person 2]: Name for person 3 [Person 3]: Tax % (0-100): Tip % (0-100): Split mode: 1) Equal  2) Weighted shares  3) Itemized
Choose mode (1-3): Subtotal (e.g. 100.00): Weight for Alex: Weight for Jordan: Weight for Dana:
================================================================
                         BILL SPLIT SUMMARY
================================================================
Person                 Subtotal        Tax        Tip      Total
----------------------------------------------------------------
Alex                      16.67       1.33       2.50      20.50
Jordan                    33.33       2.67       5.00      41.00
Dana                      50.00       4.00       7.50      61.50
----------------------------------------------------------------
GRAND TOTAL              100.00       8.00      15.00     123.00
Verified Sum == Grand Total: true (123.00 == 123.00)
================================================================
```

---

## 11. Known Limitations
- Participant names wider than 20 characters wrap or shift columns in the 64-column CLI summary table.
- Currency symbol is omitted so amounts work cleanly across any decimal currency.

---

## 12. Testing Status
- **Built**: Yes (`maven.compiler.release=21` compiled with `JBR-25.0.2`, `-Xlint:all -Werror`, zero warnings; Checkstyle + SpotBugs `-Pquality` passed with 0 findings).
- **Run**: Yes (weighted split CLI execution with tax, tip, and sum verification verified).
- **Tested**: 5 / 5 JUnit 5 tests passed (including 1,000-case random property test; 0 failed, 0 skipped).
- **Unverified**: None.
