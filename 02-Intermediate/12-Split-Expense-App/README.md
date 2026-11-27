# 12-Split-Expense-App

A Java 21 SQLite CLI expense-splitting ledger implementing a sealed `SplitStrategy` hierarchy (`Equal`, `Exact`, `Percent`, `Shares`) with exact largest-remainder cents allocation, greedy minimum-transfers settlement calculation, live expense edit/delete recomputation, settlement tracking, and Markdown/CSV exports.

---

## 1. Overview
**12-Split-Expense-App** tracks shared group expenses inside SQLite (`Database`, `LedgerService`), computes exact minor-unit shares (`Money`, `SplitStrategy`), maintains the zero-sum group balance invariant across edits/deletes/settlements, and minimizes settle-up payments via `Settler`.

---

## 2. Problem Statement
Shared trip or household trackers often split uneven totals using `double` arithmetic (dropping or creating pennies), fail to allow subset/percentage/weighted splits, leave stale cached balances after expense edits or deletions, or emit `N*(N-1)` redundant repayments instead of a minimal settle-up plan.

---

## 3. Objectives
- Model all four split modes (`Equal`, `Exact`, `Percent`, `Shares`) using a `sealed interface SplitStrategy` with exact largest-remainder distribution so shares always sum strictly to `totalCents`.
- Reject invalid percentage sums (`!= 100`) and mismatched exact splits cleanly with domain exceptions (`SplitExpenseException`).
- Persist groups (`2–20` members), expenses, per-member shares, and settlements atomically in SQLite with foreign-key cascading updates/deletes.
- Compute minimum-transfer settle-up plans using a greedy largest-creditor / largest-debtor priority queue (`Settler`).

---

## 4. Features
- **Four Exact Split Modes (`SplitStrategy`)**: Equal, Exact amounts, Percentages, and Proportional integer Shares with deterministic largest-remainder tie-breaking.
- **Dynamic Balance Recomputation**: Editing or deleting an expense updates net balances cleanly across the group.
- **Greedy Settle-Up & Settlement Recording (`Settler`)**: Recommends minimal transfers and zeroes balances cleanly as repayments are recorded.
- **CSV & Markdown Export (`LedgerService`)**: Exports balanced net tables and human-readable settle-up steps.

---

## 5. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — `sealed interface SplitStrategy`, records (`Money`, `Member`, `Expense`, `Settlement`, `Transfer`), pattern-matching `switch`.
- **Database**: SQLite (`org.xerial:sqlite-jdbc:3.54.1.0`) — required by spec for relational expenses, cascading share splits, and settlement persistence.
- **Packaging & Quality**: `maven-shade-plugin` (`3.6.2`), JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Internet / External Service Required**: No.

---

## 6. Folder Structure
```text
12-Split-Expense-App/
├── config/checkstyle.xml
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/java/dev/javaprojects/splitexpense/
    │   ├── Database.java
    │   ├── Expense.java
    │   ├── LedgerService.java
    │   ├── Main.java
    │   ├── Member.java
    │   ├── Money.java
    │   ├── Settlement.java
    │   ├── Settler.java
    │   ├── SplitExpenseException.java
    │   └── SplitStrategy.java
    └── test/java/dev/javaprojects/splitexpense/
        └── SplitExpenseTest.java
```

---

## 7. Prerequisites
- **JDK 21+** (`java` and `javac`)
- No external database server or internet connection needed

---

## 8. Build and Run

### Windows (PowerShell / CMD)
```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp clean verify -Pquality
java -jar target\split-expense-app-1.0.0.jar
java -jar target\split-expense-app-1.0.0.jar --demo
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/split-expense-app-1.0.0.jar
java -jar target/split-expense-app-1.0.0.jar --demo
```

---

## 9. Testing Instructions
```bash
./mvnw -B -ntp clean verify -Pquality
```
JaCoCo line coverage across all non-`Main` classes is `416/504` lines (`82.5%`). Tests include a 1,000-scenario seeded property test verifying zero-sum balances and full post-transfer zeroing across 2–20 members, uneven `$10.00 / 3 -> 334/333/333` cents, rejected percentage/exact mismatches, the 4-person 3-transfer case, edit/delete recomputation, settlement zeroing, and Markdown/CSV exports.

---

## 10. Demo Evidence
Captured from real invocations of `target\split-expense-app-1.0.0.jar`:

```text
> java -jar target\split-expense-app-1.0.0.jar --demo
## Group #1 Summary

| Member | Net Balance |
|---|---:|
| Alice | $90.00 |
| Bob | -$10.00 |
| Carol | -$40.00 |
| Dave | -$40.00 |

### Settle-Up Plan
- **Carol** pays **Alice**: $40.00
- **Dave** pays **Alice**: $40.00
- **Bob** pays **Alice**: $10.00
CSV Export:
member,net_balance
Alice,90.00
Bob,-10.00
Carol,-40.00
Dave,-40.00

> java -jar target\split-expense-app-1.0.0.jar --bogus
Unknown option: --bogus
(Exit code: 1)
```

---

## 11. Known Limitations
- Passing `--enable-native-access=ALL-UNNAMED` avoids JVM native-access notices from `sqlite-jdbc` on JDK 22+.
- Interactive CLI menu supports quick equal splits cleanly; percent/shares/exact splits are exposed programmatically via `LedgerService` + `SplitStrategy` and demonstrated in `--demo`.

---

## 12. Testing Status
- **Built**: Yes (`maven.compiler.release=21` compiled with `JBR-25.0.2`, `-Xlint:all -Werror`, zero warnings; Checkstyle + SpotBugs `-Pquality` passed with 0 findings).
- **Run**: Yes (`--demo` 4-person mixed-split group + Markdown/CSV export, `--help`, and `--bogus` CLI flag error exit `1`).
- **Tested**: 2 / 2 JUnit 5 test suites passed (including 1,000-scenario seeded property test, 0 failed, 0 skipped).
- **Unverified**: Interactive stdin menu loop (`runMenu`) manual walk-through (domain CRUD/splits tested directly via `LedgerService` and `--demo`).
