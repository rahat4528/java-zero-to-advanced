# Java 21 Coding Standards & Design Rules

This document establishes the engineering conventions applied across all 60 projects in `java-zero-to-advanced`.

---

## 1. Language Baseline & Style

- **Target Release**: Java 21 LTS (`maven.compiler.release=21`), compiled with `-Xlint:all` and zero warnings.
- **Level-Appropriate Idioms**:
  - **01-Beginner**: Clear, readable plain classes, `record` value types, and straightforward loops/streams suitable for learners.
  - **02-Intermediate**: Clean layering (`domain` → `service` → `cli`/`ui`), repository abstractions, `PreparedStatement` JDBC, sockets, and explicit synchronization.
  - **03-Advanced**: Interface-driven ports/adapters, deterministic state machines, virtual threads, JCA cryptography, plugin isolation, and `docs/ARCHITECTURE.md`.
- **Package Layout**: `dev.javaprojects.<projectslug>`, one top-level type per `.java` file, and **no wildcard imports**.
- **Formatting**: Google Java Style conventions checked via `config/checkstyle.xml` (2-space indentation, 100-column line limit, organized imports).

---

## 2. Domain Modeling, Money, and Time

- **Immutable Values**: Represent DTOs, rows, and value objects as `record`s. Perform defensive copies for mutable collections (`List.copyOf`, `Map.copyOf`) and guard non-null invariants with `Objects.requireNonNull`.
- **Money**: Store currency amounts as `long` minor units (cents) inside a `Money` record — never `double`. Use `BigDecimal` with explicit `RoundingMode` for percentages/rates and distribute remainders deterministically via the largest-remainder method.
- **Time**: Use `java.time` (`Instant`, `LocalDate`, `LocalDateTime`, `YearMonth`, `Duration`) exclusively; never `java.util.Date` or `Calendar`. Inject `java.time.Clock` into services for deterministic tests, and store UTC timestamps in SQLite.
- **Text Encoding**: Always pass `StandardCharsets.UTF_8` explicitly on readers, writers, streams, and byte conversions.

---

## 3. Resource Management, Errors & Logging

- **Resource Safety**: Always use `try-with-resources` for streams, JDBC `Connection`/`PreparedStatement`/`ResultSet`, sockets, and executors.
- **Error Handling**: Validate inputs at CLI/UI/API boundaries and throw explicit domain exceptions. Never swallow exceptions or call `printStackTrace()`. Call `System.exit` only in `main`.
- **Logging**: Use `System.Logger` (`System.getLogger(...)`). Never log passwords, tokens, or API keys.

---

## 4. Concurrency, Swing & Security

- **Concurrency**: Use `java.util.concurrent` primitives and virtual threads (`Executors.newVirtualThreadPerTaskExecutor()`) where appropriate. Never busy-wait; shut down executors cleanly (`close()` or `shutdown()` + `awaitTermination`). Verify thread safety with deterministic stress tests.
- **Swing UIs**: Keep `javax.swing` completely out of domain and service classes. Perform UI updates on the EDT (`SwingUtilities.invokeLater`) and blocking/long work in `SwingWorker` or background executors. Guard headless UI smoke tests with `Assumptions.assumeFalse(GraphicsEnvironment.isHeadless())`.
- **Security**: Use `SecureRandom`, `char[]` passwords zeroed after use, Argon2id via Bouncy Castle (`Argon2BytesGenerator`), constant-time comparisons (`MessageDigest.isEqual`), and standard JCA ciphers (`AES/GCM/NoPadding`, `SHA-256`, `HmacSHA256`, `ECDSA`, `Ed25519`).
- **Databases**: Use `org.xerial:sqlite-jdbc` with `PreparedStatement` only, `PRAGMA foreign_keys = ON`, `PRAGMA journal_mode = WAL` + `busy_timeout` for concurrent access, explicit transaction commit/rollback, and `PRAGMA user_version` migrations.
