# Architecture — 09-Crime-Record-Manager

> [!NOTE]
> **Fictional Educational Software Notice**: This project demonstrates role-based access control (RBAC), Argon2id password hashing, account lockout, SQLite migrations, and cryptographic hash-chained audit logs using 100% fictional test data. It is NOT certified for real law-enforcement or forensic production workflows.

---

## 1. Overview & Components

| Component | Package | Responsibility |
| --- | --- | --- |
| `PasswordHasher` | `dev.javaprojects.crimerecord` | Argon2id (`org.bouncycastle.crypto.generators.Argon2BytesGenerator`) salted hashing (`16B` salt, `32B` digest, `MessageDigest.isEqual`, zeroed `char[]`). |
| `Database` | `dev.javaprojects.crimerecord` | SQLite (`org.xerial:sqlite-jdbc`) connection factory enabling foreign keys, WAL mode, busy timeout, and `PRAGMA user_version` migrations (`v1`). |
| `AuditLogService` | `dev.javaprojects.crimerecord` | Append-only hash-chained audit table (`row_hash = SHA-256(... \| prev_hash)`) with full-table tamper verification (`verifyChain()`). |
| `AuthService` | `dev.javaprojects.crimerecord` | Session login, 5-failure / 15-minute lockout via injected `Clock`, and sliding idle session timeout. |
| `CrimeRecordService` | `dev.javaprojects.crimerecord` | Case, Person, Evidence/Chain-of-Custody, Notes CRUD, Admin-only closed-case reopening, Viewer PII masking, filtering, timeline assembly, and HTML/CSV export. |
| `FictionalSeedData` | `dev.javaprojects.crimerecord` | Populates sample fictional records cleanly (`--seed` / `--demo`). |
| `MainFrame` | `dev.javaprojects.crimerecord` | Swing login & tabbed case/evidence/audit viewer built strictly above services. |

---

## 2. Role-Based Access Control Matrix

| Capability | ADMIN | OFFICER | VIEWER |
| --- | --- | --- | --- |
| View cases & non-sensitive summaries | Yes | Yes | Yes (sensitive PII masked) |
| View full unmasked witness/person PII | Yes | Yes | **No** (redacted `***`) |
| Create/update cases, persons, notes, custody | Yes | Yes | **No** |
| Reopen a `CLOSED` case | Yes | **No** | **No** |
| Verify audit chain & inspect logs | Yes | Yes | Yes |
| Create/manage user accounts | Yes | **No** | **No** |

---

## 3. Data Flow & Security Model
```text
Login(username, char[] pw)
  ├─▶ Check lockout (lockedUntil > Clock.instant())
  ├─▶ Argon2id verify + MessageDigest.isEqual + Arrays.fill(pw, '\0')
  ├─▶ Failure -> increment consecutiveFailures (>=5 -> lock 15 min) -> AuditLog
  └─▶ Success -> reset fail counter, issue AuthSession(token, user, role, lastActive)

Every Mutating Operation(session, ...)
  ├─▶ Enforce session timeout (now > lastActive + 15 min) & RBAC permission check
  ├─▶ BEGIN TRANSACTION -> update domain table(s) -> compute next SHA-256 audit hash -> COMMIT
  └─▶ On error -> ROLLBACK + Audit failure / throw CrimeRecordException
```

---

## 4. Threading & Error Strategy
- SQLite runs in WAL mode with `busy_timeout = 5000` ms and parameterized `PreparedStatement` queries inside explicit transactions.
- Authorization, lockout, validation, and tamper errors map to `CrimeRecordException` cleanly without leaking credentials or stack traces into UI dialogs.

---

## 5. Security Notes & Known Limitations
- Argon2id parameters default to `64 MiB`, `3` iterations, `parallelism = 1` in production CLI/UI usage, while `PasswordHasher` supports test parameters to keep deterministic unit suites sub-second.
- Database SQLite files reside on local disk without SQLCipher full-file encryption; filesystem ACLs protect the database file.
- `AuditLog` hash chaining detects post-hoc row modifications/deletions inside SQLite unless an attacker possesses SQLite write access AND rewrites every subsequent row hash from the point of tampering without external anchoring.
