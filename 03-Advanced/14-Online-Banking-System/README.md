# 14-Online-Banking-System

A Java 21 double-entry SQLite banking ledger enforcing append-only immutability via SQLite triggers, exact integer minor units (`Money`), idempotency keys, daily transfer caps, teller cash deposits/withdrawals/reversals, idempotent monthly savings interest (`BigDecimal` `HALF_EVEN`), global reconciliation invariants, Bouncy Castle Argon2id authentication, and hand-written RFC 6238 TOTP MFA.

---

## 1. Overview & Architecture
**14-Online-Banking-System** uses SQLite `BEGIN IMMEDIATE` transactions with `WAL` mode and bounded `SQLITE_BUSY` retries to execute concurrent transfers cleanly (`16` threads × `500` transfers) without balance drift or lost updates. See [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) for the accounting equation and schema details.

---

## 2. Problem Statement
Concurrent financial systems fail when naive `SELECT balance` + `UPDATE balance` flows allow TOCTOU overdrafts, floating-point `double` rounding introduces penny drift, retried API calls double-debit accounts, or corrections overwrite audit history in place.

---

## 3. Objectives
- Store every monetary amount in `long` minor units (`Money(long cents)`) and require zero-sum `postings` per `journal_entries` row (`SUM(amount_cents) == 0`).
- Block any `UPDATE` or `DELETE` against `journal_entries` and `postings` at the SQLite layer via `BEFORE UPDATE` / `BEFORE DELETE` `RAISE(ABORT)` triggers.
- Enforce idempotency via `(actor_user_id, idempotency_key)` uniqueness, daily UTC transfer caps, teller-only reversals (`REVERSAL` contra-entries), and once-per-month savings interest calculation (`HALF_EVEN`).
- Implement RFC 6238 / RFC 4226 TOTP MFA (`HmacSHA1`) verified against official Appendix B vectors alongside Argon2id credential storage (`bcprov-jdk18on`).

---

## 4. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — `BigDecimal` (`HALF_EVEN`), `HmacSHA1` `Mac`, `MessageDigest.isEqual`, records, injected `Clock`.
- **Database**: `org.xerial:sqlite-jdbc:3.54.1.0` (FK ON, WAL mode, `busy_timeout = 10000`, immutable SQLite triggers).
- **Cryptography**: Bouncy Castle `org.bouncycastle:bcprov-jdk18on:1.87` for Argon2id + JCA `HmacSHA1` for RFC 6238 TOTP.
- **Packaging & Quality**: `maven-shade-plugin` (`3.6.2`), JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Internet / External Service Required**: No.

---

## 5. Folder Structure
```text
14-Online-Banking-System/
├── config/checkstyle.xml
├── docs/ARCHITECTURE.md
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/java/dev/javaprojects/banking/
    │   ├── AuthService.java
    │   ├── BankingException.java
    │   ├── Database.java
    │   ├── LedgerService.java
    │   ├── Main.java
    │   ├── Money.java
    │   └── TotpAuthenticator.java
    └── test/java/dev/javaprojects/banking/
        └── BankingTest.java
```

---

## 6. Prerequisites
- **JDK 21+** (`java` and `javac`)

---

## 7. Build and Run

### Windows (PowerShell / CMD)
```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp clean verify -Pquality
java -jar target\online-banking-system-1.0.0.jar --demo
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/online-banking-system-1.0.0.jar --demo
```

---

## 8. How to Use
- Run the automated TOTP + double-entry deposit/transfer/idempotent retry/interest + reconciliation demo:
  - `java -jar target/online-banking-system-1.0.0.jar --demo`
- Verify ledger consistency invariants against a saved SQLite ledger:
  - `java -jar target/online-banking-system-1.0.0.jar --reconcile path/to/bank-ledger.db`

---

## 9. Sample Output (`--demo`)
```text
JournalId=2 AliceCents=75300 BobCents=25000 Balanced=true
```

---

## 10. Testing Instructions
```bash
./mvnw -B -ntp clean verify -Pquality
```
`BankingTest` executes `3/3` tests (`0` failures, `0` skipped), Checkstyle passes with `0` violations, and SpotBugs reports `0` bugs. JaCoCo line coverage across all non-`Main` classes (`LedgerService`, `AuthService`, `TotpAuthenticator`, `Database`, `Money`, `BankingException`) is `498/571` (`87.2%`). Verified scenarios cover RFC 6238 Appendix B SHA-1 test vectors (`T = 59 -> 94287082` 8-digit / `287082` 6-digit, `T = 20000000000 -> 65353130`), `±30s` TOTP MFA enforcement on login, SQLite immutable trigger abort on `UPDATE`/`DELETE`, idempotent transfer replay, daily limit rejection, teller reversal, idempotent monthly savings interest, ledger reconciliation (`reconcile()`), and a `16`-thread × `500`-transfer conservation stress test preserving exact zero-sum balances.

---

## 11. Security & Accounting Guarantees
- Corrections append reversing journal postings rather than mutating historical rows (`trg_*_no_update`, `trg_*_no_delete`).
- All customer balances plus internal `SYS-CASH-VAULT` and `SYS-INTEREST-EXP` contra-accounts sum identically to `0` cents at all times.

---

## 12. Known Limitations & Engineering Decisions
- **SQLite Writer Serialization**: Concurrent transfers rely on SQLite WAL `BEGIN IMMEDIATE` serialization with bounded `SQLITE_BUSY` retries suitable for single-node embedded deployment.
