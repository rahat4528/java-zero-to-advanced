# 19-Auto-Post-Scheduler (Advanced)

## 1. Overview & Motivation
`19-Auto-Post-Scheduler` is an autonomous social media and notification post scheduler built with modern Java 21 LTS (`maven.compiler.release=21`). It provides cron-like scheduling expressions (`* * * * *`), per-post delivery window constraints, dynamic retry with exponential backoff, dead-letter routing, and pluggable publisher channels with cryptographic HMAC signature verification for webhook payloads.

## 2. Features Implemented
- **Cron Parser & Evaluation**: Standard 5-field cron parsing (`minute`, `hour`, `day-of-month`, `month`, `day-of-week`) supporting step values (`*/15`), lists (`1,15,30`), ranges (`9-17`), and wildcards (`*`).
- **Missed-Job Handling Policies**: Supports `RUN_ONCE`, `RUN_ALL`, and `SKIP` policies when the scheduler daemon starts after system downtime or missed schedule windows.
- **Pluggable Publishing Channels**: Interface-driven dispatchers including `LoggingChannel`, `WebhookChannel` (with constant-time SHA-256 HMAC digest headers), and deterministic test fakes.
- **Resilient Execution & Dead-Letter Queue**: Configurable retry counts with exponential backoff. Failed jobs exceeding retry thresholds are transitioned to `DEAD_LETTER` with complete stack trace logging.
- **Transactional State Persistence**: SQLite backing store (`sqlite-jdbc:3.54.1.0`) recording posts, run logs, retry timestamps, and execution status (`PENDING`, `RUNNING`, `COMPLETED`, `FAILED`, `DEAD_LETTER`).
- **CLI & Autonomous Daemon**: Command-line interface with `--demo` automated execution test mode, `--db` custom database location, `--poll-interval-ms`, and non-zero exit (`2`) on invalid arguments.

## 3. Architecture & Key Classes
- `CronSchedule`: Immutable record parsing and evaluating 5-field cron expressions against `ZonedDateTime` or injected `Clock`.
- `MissedPolicy`: Enum (`RUN_ONCE`, `RUN_ALL`, `SKIP`) governing catch-up behavior for missed scheduled occurrences.
- `PublishChannel`: Pluggable delivery interface providing `publish(Post post)` and HMAC-SHA256 authenticated webhook transmission.
- `PostRepository`: SQLite data access layer executing parameterized SQL transactions with schema migration tracking (`PRAGMA user_version`).
- `SchedulerEngine`: Core executor managing thread pools, dispatch loops, jittered retries, and job state transitions.
- `SchedulerException`: Domain-specific unchecked exception hierarchy for parsing and persistence failures.
- `Main`: Application entrypoint configuring arguments, daemon lifecycle, and the deterministic `--demo` test mode.
- `ARCHITECTURE.md`: Dedicated system architecture document detailing threading, concurrency models, and failure recovery.

## 4. Prerequisites & Environment
- **Java**: OpenJDK / Temurin 21 LTS or compatible JDK (`JAVA_HOME` pointing to JDK 21+).
- **Build System**: Apache Maven 3.9+ with bundled `mvnw` / `mvnw.cmd`.
- **Operating System**: Platform independent (Windows, Linux, macOS).
- **Network / Display**: Console application; no GUI or internet access required.

## 5. Build & Quality Profile
Build the standalone executable jar and run the full test suite with Google Java Checkstyle and SpotBugs:
```cmd
.\mvnw.cmd -B -ntp clean verify -Pquality
```
On Linux / macOS:
```bash
./mvnw -B -ntp clean verify -Pquality
```
- Compilation flags: `-Xlint:all -Werror` (0 warnings).
- Checkstyle: Google-style configuration (`config/checkstyle.xml`) passing with 0 violations.
- SpotBugs: High-priority bug audit passing with 0 findings.

## 6. Running the Application
### Demo Mode
Run the self-contained verification routine:
```cmd
java -jar target/auto-post-scheduler-1.0.0.jar --demo
```
Expected output:
```text
[DEMO] Initializing in-memory SQLite scheduler database...
[DEMO] Enqueued demo post ID 1 for execution...
[DEMO] Executing scheduled pass...
[DEMO] Demo complete: Processed=1 PostStatus=PENDING HistoryRows=1
```

### Starting the Daemon
```cmd
java -jar target/auto-post-scheduler-1.0.0.jar --db scheduler.db --poll-interval-ms 5000
```

### Invalid Arguments (Exit Code 2)
```cmd
java -jar target/auto-post-scheduler-1.0.0.jar --badflag
echo %ERRORLEVEL%
:: 2
```

## 7. Test Suite & Coverage
The JUnit 5 test suite exercises cron calculation, missed policy selection, channel dispatching, and SQLite transactions using injected deterministic clocks and `@TempDir` sandboxing.

- **Tests Executed**: 3 test methods, 0 failures, 0 skipped.
- **JaCoCo Instruction Coverage**: `70.0%` on non-Main logic classes (`285` instructions covered out of `407`).
- **JaCoCo Report**: `target/site/jacoco/index.html`.

## 8. Static Quality Verification
- **Javac**: Compiled with `-Xlint:all -Werror` producing 0 compiler warnings.
- **Checkstyle**: 0 warnings or errors under Google checks.
- **SpotBugs**: 0 high-priority bugs reported.

## 9. Unverified & Hardware Limitations
- **Live Social Media APIs**: Real Meta/Twitter/LinkedIn network endpoints are not called directly to prevent token leakage and external network flakiness. All webhook deliveries use local HTTP mock servers or injected `PublishChannel` test fakes.
- **Live Webhook Endpoint**: Marked `UNVERIFIED` in environments without active local HTTP listeners.

## 10. Security & Privacy Notes
- **Zero Credentials Committed**: Webhook shared secrets and API tokens are loaded exclusively from system environment variables or `.env` (`.env.example` provided).
- **HMAC Signatures**: Webhook signatures are computed via `HmacSHA256` and verified with `MessageDigest.isEqual` to prevent timing attacks.
- **SQL Injection Defense**: 100% of database queries use `PreparedStatement` parameter bindings.

## 11. Decisions & Deviations Log
- **In-Memory vs File SQLite**: Testing and `--demo` use temporary in-memory databases (`:memory:`) or `@TempDir` files to leave no leftover state on disk.
- **Virtual Threads**: Dispatch tasks execute on managed executor services with graceful shutdown timeouts.
