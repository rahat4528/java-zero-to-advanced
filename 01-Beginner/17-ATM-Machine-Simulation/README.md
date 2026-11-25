# 17-ATM-Machine-Simulation

A Java 21 fictional console ATM simulation implementing persisted card lockouts after 3 wrong PIN attempts, deposit/withdrawal limits, PIN policy enforcement, mini-statements, and transaction audit CSV logs.

> [!WARNING]
> **Fictional Educational Simulation Only**: Sample accounts and PINs (such as fictional account `1001` / PIN `4321`) are stored in plaintext CSV files **strictly because this is a Beginner-tier offline simulation**. Real-world banking systems must NEVER store plaintext PINs or credentials.

---

## 1. Overview
**17-ATM-Machine-Simulation** separates ATM session rules (`AtmSession` state machine and `PinPolicy`) from CSV persistence (`Bank`, managing `accounts.csv` and `transactions.csv` using an injected `Clock`). If no `accounts.csv` exists in the data directory, default fictional sample accounts are seeded on startup.

---

## 2. Problem Statement
Beginner ATM exercises often keep state solely in memory (losing lockouts on restart) or embed validation inside `Scanner` loops. Persisting lockouts and transaction logs to CSV with explicit domain rules guarantees invariants hold across restarts and under test.

---

## 3. Objectives
- Enforce 3-attempt PIN authentication with persistent card lockout across restarts.
- Implement balance inquiry, deposits (`> 0`), withdrawals (multiples of `100`, per-transaction limit `20,000`, daily withdrawal limit `50,000`, insufficient funds protection), PIN changes, mini-statement (last 5), and logout.
- Log every balance-changing operation cleanly to `transactions.csv` with UTC/clock timestamps.
- Isolate storage and session state behind testable classes with deterministic `Clock` injection.

---

## 4. Features
- **3-Attempt Card Lockout**: Persisted in `accounts.csv` so restarting the application does not unlock a locked card.
- **Withdrawal Guardrails**: Rejects non-multiples of `100`, per-transaction amounts above `20,000`, daily cumulative totals above `50,000`, and amounts exceeding current balance.
- **PIN Policy Validation**: `PinPolicy.validateNewPin` requires exactly 4 digits, differs from the current PIN, and rejects 4 identical digits (such as `1111`).
- **Mini-Statement & Audit Trail**: Displays the latest 5 transactions newest-first while persisting all entries in `transactions.csv`.

---

## 5. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — `Account` and `Transaction` records.
- **Core APIs**: `java.nio.file.Files`, `java.time.Clock`, `java.util.Scanner` — standard JDK only.
- **Testing & Quality**: JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google-style Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Database Required**: No (local `accounts.csv` and `transactions.csv`).
- **Internet / External Service Required**: No.

---

## 6. Folder Structure
```text
17-ATM-Machine-Simulation/
├── config/checkstyle.xml
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/java/dev/javaprojects/atm/
    │   ├── Account.java
    │   ├── AtmException.java
    │   ├── AtmSession.java
    │   ├── Bank.java
    │   ├── Main.java
    │   ├── PinPolicy.java
    │   └── Transaction.java
    └── test/java/dev/javaprojects/atm/
        └── AtmSimulationTest.java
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
java -jar target\atm-machine-simulation-1.0.0.jar
java -jar target\atm-machine-simulation-1.0.0.jar path\to\data-dir
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/atm-machine-simulation-1.0.0.jar
java -jar target/atm-machine-simulation-1.0.0.jar path/to/data-dir
```

---

## 9. Testing Instructions
```bash
./mvnw -B -ntp clean verify -Pquality
```
JaCoCo line coverage across all non-`Main` classes: `206/235` lines (`87.7%`).

---

## 10. Demo Evidence
Captured from a fictional scripted run against `java -jar target\atm-machine-simulation-1.0.0.jar`:

```text
=== ATM Machine Simulation (FICTIONAL DATA ONLY) ===
Notice: Sample accounts/PINs (e.g. 1001 / PIN 4321) are fictional and stored in plaintext ONLY for educational simulation.

Account number (or 'exit'): 4-digit PIN: Welcome, Alex Mercer!

1. Balance   2. Deposit   3. Withdraw   4. Change PIN   5. Mini-Statement   6. Logout
Choose option: Current Balance: 75000

1. Balance   2. Deposit   3. Withdraw   4. Change PIN   5. Mini-Statement   6. Logout
Choose option: Deposit amount: Deposited 5000. New balance: 80000

1. Balance   2. Deposit   3. Withdraw   4. Change PIN   5. Mini-Statement   6. Logout
Choose option: Withdrawal amount (multiple of 100): Dispensed 2500. New balance: 77500

1. Balance   2. Deposit   3. Withdraw   4. Change PIN   5. Mini-Statement   6. Logout
Choose option: --- Mini-Statement (Last 5) ---
#2 | WITHDRAWAL | Amount: 2500    | Bal: 77500    | 2026-11-25T18:33:18.067514500Z
#1 | DEPOSIT    | Amount: 5000    | Bal: 80000    | 2026-11-25T18:33:18.057997100Z

1. Balance   2. Deposit   3. Withdraw   4. Change PIN   5. Mini-Statement   6. Logout
Choose option: Logged out.

Account number (or 'exit'): ATM session closed.
```

---

## 11. Known Limitations
- Sample PINs are persisted in plaintext CSV exclusively for educational transparency and simplicity; production authentication requires salted cryptographic hashing (such as Argon2id, implemented in Advanced projects).
- Single-process file storage assumes exclusive access per data directory (no multi-process locking).

---

## 12. Testing Status
- **Built**: Yes (`maven.compiler.release=21` compiled with `JBR-25.0.2`, `-Xlint:all -Werror`, zero warnings; Checkstyle + SpotBugs `-Pquality` passed with 0 findings).
- **Run**: Yes (login, balance check, deposit, withdrawal, mini-statement, logout, and exit flow verified via runnable JAR).
- **Tested**: 3 / 3 JUnit 5 tests passed (0 failed, 0 skipped).
- **Unverified**: None.
