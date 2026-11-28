# 05-Budget-Tracker-App

A Java 21 SQLite personal and household budget manager supporting Cash/Bank/Card accounts, hierarchical category roll-ups with 80%/100% budget alert thresholds, zero-sum linked transfers, idempotent weekly/monthly recurring postings with month-end clamping (`31st -> Feb 28/29`), column-mapped CSV import/export, schema migrations (`v1 -> v3`), `VACUUM INTO` backups, Swing dashboards, and custom Java2D vector analytics charts.

---

## 1. Overview & Architecture
**05-Budget-Tracker-App** separates versioned SQLite schema migrations (`Database`), transactional accounting (`TransactionService`), recursive hierarchical budgets (`BudgetService`), idempotent schedule generation (`RecurringService`), and analytics/CSV (`ReportService`) from Swing presentation (`BudgetFrame`, `DashboardChartsPanel`). See [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) for details.

---

## 2. Chart Library Choice (`Custom Java2D` vs `JFreeChart`)
Dashboard visuals (**Category Expense Pie**, **Monthly Income vs Expense Bars**, and **Cumulative Balance Line**) use **custom Java2D** (`DashboardChartsPanel`) rather than adding JFreeChart (~1.5 MB runtime jars). The pure domain aggregation series (`PieSlice`, `MonthlyBar`, `BalancePoint`) live inside `ReportService`, allowing 100% deterministic headless validation while keeping the shaded binary lean and Swing rendering crisp.

---

## 3. Problem Statement
Personal finance tools commonly suffer from floating-point rounding drift, duplicated recurring entries when reopened multiple times on startup, budget limits that ignore child subcategories, broken month-end billing schedules in February, and transfers double-counted as expenses.

---

## 4. Objectives
- Store all currency strictly in signed integer minor units (`Money(long cents)`) and enforce double-row linked transfer pairs preserving aggregate net balance (`TransactionService`).
- Implement `PRAGMA user_version` migrations cleanly across `v1 -> v2 -> v3` and export consistent backups via SQLite `VACUUM INTO`.
- Roll up descendant category spending into ancestor monthly budgets (`WARNING_80`, `EXCEEDED_100`) and run recurring rules idempotently with leap-year-aware month-end clamping.
- Provide custom CSV column mapping (`CsvColumnMap`) reporting exact bad line numbers and enforce ledger invariant conservation (`balance == sum(opening) + sum(transactions)`).

---

## 5. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — immutable records (`Money`, `AccountView`, `CategoryView`, `TransactionView`, `BudgetStatus`, `RecurringRule`, `PieSlice`, `MonthlyBar`, `BalancePoint`, `CsvColumnMap`, `CsvImportResult`), switch expressions, text blocks.
- **Database**: `org.xerial:sqlite-jdbc:3.54.1.0` (foreign keys ON, WAL journal, busy timeout, parameterized queries, `VACUUM INTO`).
- **UI**: Swing + custom Java2D charts (`DashboardChartsPanel`).
- **Packaging & Quality**: `maven-shade-plugin` (`3.6.2`), JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Internet / External Service Required**: No.

---

## 6. Folder Structure
```text
05-Budget-Tracker-App/
├── config/checkstyle.xml
├── docs/ARCHITECTURE.md
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/java/dev/javaprojects/budgettracker/
    │   ├── BudgetException.java
    │   ├── BudgetFrame.java
    │   ├── BudgetService.java
    │   ├── DashboardChartsPanel.java
    │   ├── Database.java
    │   ├── Main.java
    │   ├── Money.java
    │   ├── RecurringService.java
    │   ├── ReportService.java
    │   └── TransactionService.java
    └── test/java/dev/javaprojects/budgettracker/
        └── BudgetTrackerTest.java
```

---

## 7. Prerequisites
- **JDK 21+** (`java` and `javac`)
- Desktop display for the Swing dashboard (`--demo` and tests execute headlessly)

---

## 8. Build and Run

### Windows (PowerShell / CMD)
```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp clean verify -Pquality
java -jar target\budget-tracker-app-1.0.0.jar
java -jar target\budget-tracker-app-1.0.0.jar --demo
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/budget-tracker-app-1.0.0.jar
java -jar target/budget-tracker-app-1.0.0.jar --demo
```

---

## 9. Testing Instructions
```bash
./mvnw -B -ntp clean verify -Pquality
```
JaCoCo line coverage across core DB/finance services is `543/687` (`79.0%`, with `Money` `92.3%`, `BudgetService` `88.8%`, `TransactionService` `82.3%`, `RecurringService` `78.4%`, `Database` `76.0%`), and `611/890` (`68.7%`) across all non-`Main` classes including Swing chart rendering. Tests verify parent-child budget roll-ups hitting `WARNING_80` / `EXCEEDED_100`, net-zero transfers, idempotent duplicate-free recurring runs, leap-year/February month-end clamping (`31st -> Feb 28 / Feb 29`), swapped CSV column imports reporting exact bad row lines, legacy `v1 -> v3` schema upgrade, `VACUUM INTO` backups, ledger conservation, and EDT UI frame disposal.

---

## 10. Demo Evidence
Captured from real invocations of `target\budget-tracker-app-1.0.0.jar`:

```text
> java -jar target\budget-tracker-app-1.0.0.jar --demo
Schema=3 NetBalance=$995.00 BudgetAlert=WARNING_80 RecurringRun1=2 Run2=0 Invariant=true

> java -jar target\budget-tracker-app-1.0.0.jar --badflag
Error: Unknown option: --badflag
(Exit code: 2)
```

---

## 11. Known Limitations & Notes
- Default persistence file is `~/.budget-tracker-app/budget.db` unless `--db <path>` is passed.
- Interactive human button/dialog testing inside the live Swing UI is **UNVERIFIED** visually beyond EDT dashboard setup, rendering checks, and service integration tests.

---

## 12. Testing Status
- **Built**: Yes (`maven.compiler.release=21` compiled with `-Xlint:all -Werror`, zero warnings; Checkstyle + SpotBugs `-Pquality` passed with 0 findings).
- **Run**: Yes (`--demo` schema v3, hierarchical 80% budget alert, zero-duplicate recurring run, and invariant verification; `--badflag` exiting `2`).
- **Tested**: 4 / 4 JUnit 5 tests passed (0 failed, 0 skipped).
- **Unverified**: Live interactive manual mouse workflows across Swing modal dialogs.
