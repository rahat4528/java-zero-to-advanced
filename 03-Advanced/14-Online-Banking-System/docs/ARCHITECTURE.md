# Architecture — 14-Online-Banking-System

## 1. Overview & Goals
**14-Online-Banking-System** is a concurrency-safe double-entry SQLite banking ledger enforcing immutable append-only postings (`BEFORE UPDATE` / `BEFORE DELETE` SQLite `RAISE(ABORT)` triggers), zero-sum transactions (`Money` long minor units), idempotency keys, daily transfer caps, teller deposits/withdrawals/reversals, monthly savings interest, full ledger reconciliation, Argon2id user authentication, and hand-written RFC 6238 TOTP MFA.

---

## 2. Double-Entry & Immutability Model
```text
Journal Transaction (id, idempotency_key, type, description, posted_at_utc)
  ├─▶ Posting A: account_id = from_account, amount_cents = -5000  (Debit)
  └─▶ Posting B: account_id = to_account,   amount_cents = +5000  (Credit)
      Invariant: SUM(postings.amount_cents) == 0 per journal_id
      Triggers: BEFORE UPDATE / BEFORE DELETE ON journal_entries & postings -> ABORT
```

Every balance is derived consistently and cached transactionally (`balance_cents`) inside SQLite `BEGIN IMMEDIATE` transactions. Corrections never mutate history: `reverseTransaction(...)` creates a brand-new linked reversal journal entry with negated postings.

---

## 3. Core Components

| Class | Responsibility |
| --- | --- |
| `BankingException` | Domain runtime exception covering insufficient funds, daily limit, idempotency conflicts, MFA failures, RBAC, and storage errors. |
| `Money` | Signed 64-bit integer minor units (`cents`) with `BigDecimal` percentage/interest math (`RoundingMode.HALF_EVEN`). |
| `TotpAuthenticator` | Hand-written RFC 6238 / RFC 4226 TOTP generator and constant-time verifier (`HmacSHA1`, 30s time step, `±1` drift window). |
| `Database` | SQLite WAL + FK + `busy_timeout = 10000`, `PRAGMA user_version = 1`, immutable append-only SQLite triggers on `journal_entries` and `postings`. |
| `AuthService` | Argon2id login (`bcprov-jdk18on`), TOTP secret enrollment/check, and active role verification (`CUSTOMER`, `TELLER`, `ADMIN`). |
| `LedgerService` | Idempotent `transfer`, `deposit`, `withdraw`, `reverseTransaction`, idempotent `postMonthlyInterest`, `reconcile`, and daily limit calculation. |

---

## 4. Concurrency & Error Strategy
- Multi-threaded transfers execute inside SQLite `BEGIN IMMEDIATE` transactions with `PRAGMA busy_timeout = 10000` (and clean `SQLITE_BUSY` bounded retry safety if contended) so concurrent debit/credit pairs cannot interleave balance checks (`TOCTOU` elimination).
- Duplicate retries with identical `(actor, idempotencyKey)` return the originally committed `JournalReceipt` idempotently without re-debiting.

---

## 5. Security & Known Limitations
- Passwords use Bouncy Castle Argon2id; TOTP secrets are verified in constant time over UTF-8/Base32 decoded keys (`MessageDigest.isEqual`).
- Single-node SQLite WAL file storage serializes concurrent writers cleanly; distributed multi-node consensus is out of scope.
