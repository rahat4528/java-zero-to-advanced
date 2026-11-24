# 60 Java Projects — Zero to Advanced

Welcome to the **60 Java Projects — Zero to Advanced** (`java-zero-to-advanced`) repository. This is an extensive, self-contained collection of **60 completely independent Java 21 applications** designed to guide developers from core Java syntax and Swing fundamentals up to concurrency, networking, SQLite persistence, cryptography, plugin architectures, and computer vision pipelines.

Every single project is standalone: it ships with its own `pom.xml`, Maven Wrapper (`mvnw`, `mvnw.cmd`, `.mvn/`), JUnit 5 test suite, JaCoCo coverage configuration, `-Pquality` Checkstyle + SpotBugs profile, and dedicated documentation. There are **zero cross-project dependencies**, allowing you to build, test, and run any project in complete isolation.

---

## 🎯 Repository Objectives

1. **Mastery of Modern Java 21 LTS**: Progress smoothly from plain classes, loops, and collections to records, sealed types, switch expressions, `java.time`, NIO.2, `HttpClient`, virtual threads, and JCA cryptography.
2. **Zero Shared Dependencies**: Every project compiles, packages, and passes tests standalone with `./mvnw -B -ntp clean verify` (`mvnw.cmd` on Windows).
3. **Strict Static & Runtime Quality**: Every project compiles cleanly with `-Xlint:all` and zero warnings, enforces Google-style Checkstyle and high-priority SpotBugs checks under `-Pquality`, and validates deterministic behavior with JUnit 5 fakes and injected `Clock`/`Random` dependencies.
4. **Practical Architecture**: Domain logic and services are strictly separated from CLI/Swing presentation layers, backed by SQLite repositories (`PreparedStatement` only), explicit error hierarchies, and immutable value types.
5. **Honest & Reproducible Verification**: External services, cameras, audio hardware, and native libraries sit behind clean interfaces with deterministic fakes and documented verification boundaries.

---

## 🗺️ Learning Progression

The curriculum spans three tiers of 20 projects each:

```mermaid
flowchart TD
    subgraph Level1 ["01-Beginner (Projects 01-20)"]
        B1["Variables, Loops & Input Validation"]
        B2["Strings, Collections & Records"]
        B3["File I/O, CSV & Text Templates"]
        B4["java.time & HttpClient Basics"]
        B5["Desktop UIs with Swing & Timers"]
    end

    subgraph Level2 ["02-Intermediate (Projects 01-20)"]
        I1["Polymorphism, Streams & NIO.2"]
        I2["SQLite JDBC, Transactions & Migrations"]
        I3["Multithreading, Locks & Conditions"]
        I4["TCP Sockets, Framing & REST APIs"]
        I5["Swing Tables, Audio & PDF Rendering"]
    end

    subgraph Level3 ["03-Advanced (Projects 01-20)"]
        A1["Plugin ClassLoaders & javac Tree API"]
        A2["JCA Crypto, Argon2id & Hash-Chained Audits"]
        A3["TCP+UDP Netcode & Double-Entry Ledgers"]
        A4["Chunked Cloud Storage & Sandboxed Judge"]
        A5["OpenCV, Tess4J OCR & TF-IDF Ranking"]
    end

    Level1 --> Level2
    Level2 --> Level3
```

---

## 📚 Complete Project Index

### 01-Beginner (Fundamentals, File I/O & Basic Swing)
| # | Project | Description | Technologies |
|---|---|---|---|
| 01 | [01-Grade-Calculator](01-Beginner/01-Grade-Calculator/) | Calculates subject percentages, letter grades, credit-weighted GPA, and pass/fail reports. | Java 21, `BigDecimal`, Console I/O |
| 02 | [02-Digital-Clock-UI](01-Beginner/02-Digital-Clock-UI/) | Real-time Swing digital clock with second-boundary timer, timezones, and persisted settings. | Java 21, Swing, `java.time`, Properties |
| 03 | [03-Unit-Converter](01-Beginner/03-Unit-Converter/) | Multi-category unit converter across length, mass, temperature, volume, speed, and data size. | Java 21, `MathContext`, Deque History |
| 04 | [04-Contact-Saver-CLI](01-Beginner/04-Contact-Saver-CLI/) | Contact manager with search, validation, edit/delete confirmation, and RFC-4180 CSV persistence. | Java 21, Records, RFC-4180 CSV |
| 05 | [05-Offline-Chat-App](01-Beginner/05-Offline-Chat-App/) | Offline rule-based chatbot with wildcard pattern matching, commands, and transcript history. | Java 21, Pattern Engine, File I/O |
| 06 | [06-Library-Manager-CLI](01-Beginner/06-Library-Manager-CLI/) | Book catalog and loan circulation CLI with overdue fines, ISBN validation, and CSV storage. | Java 21, `java.time.Clock`, CSV Storage |
| 07 | [07-Random-Quote-Generator](01-Beginner/07-Random-Quote-Generator/) | Shuffle-bag quote viewer with category counts, seeded reproducibility, and quote appending. | Java 21, Generics, `Random`, File I/O |
| 08 | [08-Number-Word-Converter](01-Beginner/08-Number-Word-Converter/) | Bidirectional integer-to-English words and ordinals converter supporting batch stdin mode. | Java 21, String Parsing, Lookup Tables |
| 09 | [09-Bill-Splitter](01-Beginner/09-Bill-Splitter/) | Group bill splitter supporting equal, weighted, and itemized modes with largest-remainder cents. | Java 21, `Money` Record, `BigDecimal` |
| 10 | [10-Palindrome-Word-Checker](01-Beginner/10-Palindrome-Word-Checker/) | Unicode code-point palindrome checker, longest palindromic substring finder, and batch checker. | Java 21, Code Points, Two-Pointer |
| 11 | [11-Quiz-Game-UI](01-Beginner/11-Quiz-Game-UI/) | Swing multiple-choice quiz with shuffled options, instant feedback, and persisted top-10 scores. | Java 21, Swing, State Machine, File I/O |
| 12 | [12-Internet-Speed-Tester](01-Beginner/12-Internet-Speed-Tester/) | HTTP HEAD latency/jitter and download throughput tester with `--mock` offline mode and CSV log. | Java 21, `HttpClient`, Gateway Interface |
| 13 | [13-Calendar-Reminder-App](01-Beginner/13-Calendar-Reminder-App/) | ANSI month grid renderer and event reminder CLI with 7-day upcoming views and CSV storage. | Java 21, `YearMonth`, `LocalDate`, CSV |
| 14 | [14-Typing-Speed-Test](01-Beginner/14-Typing-Speed-Test/) | Line-mode typing test measuring WPM, character accuracy, error lists, and persisted high scores. | Java 21, Difficulty Passages, CSV |
| 15 | [15-Temperature-Converter-GUI](01-Beginner/15-Temperature-Converter-GUI/) | Live Swing converter across °C, °F, K, and °R with absolute-zero guard, presets, and clipboard copy. | Java 21, Swing, Document Listeners |
| 16 | [16-BMI-Calculator](01-Beginner/16-BMI-Calculator/) | Metric/imperial BMI calculator with WHO categories, healthy weight range, and CSV history. | Java 21, Input Validation, CSV |
| 17 | [17-ATM-Machine-Simulation](01-Beginner/17-ATM-Machine-Simulation/) | Fictional ATM state machine with persistent 3-attempt lockout, withdrawal limits, and mini-statements. | Java 21, State Machine, CSV Ledger |
| 18 | [18-Mad-Libs-Generator](01-Beginner/18-Mad-Libs-Generator/) | Template story parser supporting indexed placeholders, escaped braces, and `--random-fill` demos. | Java 21, Tokenizer, Template Files |
| 19 | [19-Email-Format-Validator](01-Beginner/19-Email-Format-Validator/) | Hand-written email syntax parser vs regex comparison mode (`--diff`) and batch file validation. | Java 21, Parser, Regex Diagnostics |
| 20 | [20-Stopwatch-Timer-GUI](01-Beginner/20-Stopwatch-Timer-GUI/) | Monotonic `System.nanoTime` Swing stopwatch with lap/split highlights and countdown timer alerts. | Java 21, Swing, Monotonic Time Source |

---

### 02-Intermediate (OOP, SQLite, Concurrency & Networking)
| # | Project | Description | Technologies |
|---|---|---|---|
| 01 | [01-File-Zipper-Tool](02-Intermediate/01-File-Zipper-Tool/) | ZIP archiver CLI with compression levels, CRC verification, progress bar, and zip-slip protection. | Java 21, `java.util.zip`, NIO.2, CLI |
| 02 | [02-Student-Record-Database](02-Intermediate/02-Student-Record-Database/) | Academic student, course, and enrollment manager with CGPA transcripts and SQLite migrations. | Java 21, SQLite JDBC, PreparedStatements |
| 03 | [03-Typing-Tutor-GUI](02-Intermediate/03-Typing-Tutor-GUI/) | Interactive Swing touch-typing tutor with on-screen key highlighting, JSON lessons, and SQLite stats. | Java 21, Swing, Jackson, SQLite JDBC |
| 04 | [04-Group-Chat-App](02-Intermediate/04-Group-Chat-App/) | Multi-client TCP chat server/client using virtual threads, 4-byte framed JSON, and private messages. | Java 21, Sockets, Virtual Threads, Jackson |
| 05 | [05-Inventory-Manager-UI](02-Intermediate/05-Inventory-Manager-UI/) | Swing inventory manager with sortable `JTable`, transactional stock movements, and low-stock alerts. | Java 21, Swing, SQLite JDBC, CSV |
| 06 | [06-Car-Rental-System](02-Intermediate/06-Car-Rental-System/) | Fleet rental CLI with polymorphic vehicles, half-open booking overlap checks, and pricing rules. | Java 21, OOP Hierarchy, SQLite JDBC |
| 07 | [07-Notes-Saver-App](02-Intermediate/07-Notes-Saver-App/) | Swing note manager with Markdown preview, debounced autosave, trash/restore, and FTS5/LIKE search. | Java 21, Swing, commonmark-java, SQLite |
| 08 | [08-Image-Filter-Tool](02-Intermediate/08-Image-Filter-Tool/) | Hand-written pixel convolution and filter pipeline tool with optional parallel row processing. | Java 21, `BufferedImage`, Parallel Streams |
| 09 | [09-Weather-API-Fetcher](02-Intermediate/09-Weather-API-Fetcher/) | Open-Meteo CLI client with TTL JSON caching, stale offline fallback, and exponential retry logic. | Java 21, `HttpClient`, Jackson, Cache |
| 10 | [10-Desktop-Notification-App](02-Intermediate/10-Desktop-Notification-App/) | Scheduled Swing & system-tray notifier with recurring rules, DND windows, and JSON persistence. | Java 21, Swing, `SystemTray`, Jackson |
| 11 | [11-LAN-Tic-Tac-Toe](02-Intermediate/11-LAN-Tic-Tac-Toe/) | Host-authoritative LAN Tic-Tac-Toe over TCP with heartbeats, rematch swap, and Swing board UI. | Java 21, TCP Sockets, Swing |
| 12 | [12-Split-Expense-App](02-Intermediate/12-Split-Expense-App/) | Group expense ledger computing balanced splits and minimum-transfer settle-up plans in SQLite. | Java 21, Sealed Strategies, SQLite JDBC |
| 13 | [13-Resume-Builder-Tool](02-Intermediate/13-Resume-Builder-Tool/) | CLI wizard and template engine exporting JSON profiles to Markdown, escaped HTML themes, and text. | Java 21, Jackson, Custom Template Engine |
| 14 | [14-PDF-Generator-App](02-Intermediate/14-PDF-Generator-App/) | Markdown-lite to paginated PDF compiler with font-metric wrapping, tables, images, and page headers. | Java 21, Apache PDFBox, AST Parser |
| 15 | [15-Quiz-Timer-App](02-Intermediate/15-Quiz-Timer-App/) | Timed Swing quiz with countdown bar, streak bonuses, 50/50/+10s lifelines, and SQLite score history. | Java 21, Swing, Jackson, SQLite JDBC |
| 16 | [16-Voice-Command-App](02-Intermediate/16-Voice-Command-App/) | Offline voice/text command dispatcher using Vosk grammar recognition, timers, and note persistence. | Java 21, Vosk Java, `javax.sound.sampled` |
| 17 | [17-Phonebook-with-Database](02-Intermediate/17-Phonebook-with-Database/) | Relational phonebook with normalized search, duplicate merging, vCard 3.0/CSV I/O, and CLI scripting. | Java 21, SQLite JDBC, vCard 3.0 |
| 18 | [18-Reminder-Alarm-App](02-Intermediate/18-Reminder-Alarm-App/) | Condition-awaited alarm scheduler generating procedural sine tones via `SourceDataLine` and JSON storage. | Java 21, `Lock`/`Condition`, Sound API |
| 19 | [19-Music-Player-App](02-Intermediate/19-Music-Player-App/) | Streaming Swing audio player with shuffle-bag, repeat modes, `.m3u8` playlists, and WAV/MP3 support. | Java 21, Swing, Sound API, mp3spi |
| 20 | [20-File-Explorer-GUI](02-Intermediate/20-File-Explorer-GUI/) | Lazy `JTree` + sortable table Swing file manager with cancelable `SwingWorker` copy/move/search. | Java 21, Swing, `SwingWorker`, NIO.2 |

---

### 03-Advanced (Architecture, Security, Distributed Systems & Vision)
| # | Project | Description | Technologies |
|---|---|---|---|
| 01 | [01-Face-Detection-App](03-Advanced/01-Face-Detection-App/) | Face detection pipeline across images, folders, video, and webcam using OpenCV Haar/DNN and NMS. | Java 21, `org.openpnp:opencv`, Jackson |
| 02 | [02-Java-Code-Editor](03-Advanced/02-Java-Code-Editor/) | Tabbed Swing code editor with incremental JSON-driven syntax highlighting, bracket matching, and WatchService. | Java 21, Swing, Tokenizer, Jackson |
| 03 | [03-AI-Chatbot-Tool](03-Advanced/03-AI-Chatbot-Tool/) | Streaming SSE LLM REPL with token-budget trimming, retry backoff, secret redaction, and mock mode. | Java 21, `HttpClient` SSE, Jackson |
| 04 | [04-Multiplayer-LAN-Game](03-Advanced/04-Multiplayer-LAN-Game/) | "Orb Rush" authoritative 30 Hz arena game using TCP lobbies, UDP binary snapshots, and prediction. | Java 21, TCP + NIO UDP, Java2D, `NetSim` |
| 05 | [05-Budget-Tracker-App](03-Advanced/05-Budget-Tracker-App/) | Personal finance Swing app with double-entry transfers, recurring rules, category budgets, and charts. | Java 21, Swing, JFreeChart, SQLite JDBC |
| 06 | [06-Custom-IDE-Plugin](03-Advanced/06-Custom-IDE-Plugin/) | Multi-module Swing editor host loading isolated `URLClassLoader` plugin JARs via `ServiceLoader`. | Java 21, Maven Multi-Module, `ServiceLoader` |
| 07 | [07-Java-Compiler-UI](03-Advanced/07-Java-Compiler-UI/) | Swing IDE compiling via `javax.tools`, finding main classes with Tree API, running timed JVMs, and lexing. | Java 21, `javax.tools`, Tree API, Swing |
| 08 | [08-Digital-Signature-Maker](03-Advanced/08-Digital-Signature-Maker/) | Encrypted PKCS#8 ECDSA/RSA/Ed25519 file signing CLI paired with a Swing signature pad & stamper. | Java 21, JCA Crypto, Swing Graphics2D |
| 09 | [09-Crime-Record-Manager](03-Advanced/09-Crime-Record-Manager/) | Educational fictional case manager with Argon2id auth, RBAC matrix, custody tracking, and hash-chained audit. | Java 21, Swing, Bouncy Castle, SQLite |
| 10 | [10-GPS-Location-Tracker](03-Advanced/10-GPS-Location-Tracker/) | NMEA GGA/RMC tracker across serial/TCP/file/simulator sources exporting GPX 1.1, CSV, and track plots. | Java 21, jSerialComm, `XMLStreamWriter` |
| 11 | [11-Encryption-Decryption-Tool](03-Advanced/11-Encryption-Decryption-Tool/) | Constant-memory chunked AES-256-GCM file cipher (`JAVAENC1`) using Argon2id/PBKDF2 and authenticated headers. | Java 21, JCA AES-GCM, Bouncy Castle |
| 12 | [12-YouTube-Video-Downloader](03-Advanced/12-YouTube-Video-Downloader/) | Resumable HTTP(S) download manager with Range validation, segmented fetching, throttling, and SHA-256 verify. | Java 21, `HttpClient`, Concurrency, Jackson |
| 13 | [13-Cloud-Storage-App](03-Advanced/13-Cloud-Storage-App/) | Chunked cloud file server (`HttpServer`/`HttpsServer`) and `cloudctl` client with Argon2id, quotas, and shares. | Java 21, `HttpServer`, SQLite, Bouncy Castle |
| 14 | [14-Online-Banking-System](03-Advanced/14-Online-Banking-System/) | Fictional double-entry banking server + CLI with idempotent transfers, SQLite triggers, and RFC 6238 TOTP. | Java 21, Virtual Threads, SQLite Triggers |
| 15 | [15-OCR-Scanner-Tool](03-Advanced/15-OCR-Scanner-Tool/) | Java image preprocessor (Otsu/adaptive threshold, deskew) driving Tess4J OCR to text, TSV, and PDF. | Java 21, Tess4J, Image Processing |
| 16 | [16-Face-Login-Authentication](03-Advanced/16-Face-Login-Authentication/) | Quality-checked face enrollment and encrypted embedding matching with Argon2id lockout fallback & FAR/FRR eval. | Java 21, `org.openpnp:opencv`, AES-GCM |
| 17 | [17-Resume-Ranker-App](03-Advanced/17-Resume-Ranker-App/) | Fictional resume ranker combining PDFBox extraction, TF-IDF cosine similarity, skill synonyms, and blind mode. | Java 21, Apache PDFBox, Jackson, NLP |
| 18 | [18-Coding-Test-Platform](03-Advanced/18-Coding-Test-Platform/) | CLI Java online judge with isolated subprocess execution, verdict/resource limits, ACM scoring, and Docker mode. | Java 21, `ProcessBuilder`, SQLite, Docker |
| 19 | [19-Auto-Post-Scheduler](03-Advanced/19-Auto-Post-Scheduler/) | Atomic-claiming SQLite post scheduler daemon with cron-lite rules, backoff retries, and HMAC webhooks. | Java 21, SQLite WAL, `HttpClient`, HMAC |
| 20 | [20-Hotel-Booking-System](03-Advanced/20-Hotel-Booking-System/) | Transactional Swing PMS with dynamic pricing, half-open room availability grid, housekeeping, and ADR/RevPAR. | Java 21, Swing, SQLite WAL, RBAC |

---

## 🚀 Quick Start Guide

### Prerequisites
- **JDK 21 LTS+** (`java -version` and `javac -version` must point to a JDK, not a JRE)
- **Maven Wrapper**: Included in every project (`./mvnw` on Linux/macOS, `mvnw.cmd` on Windows) — no global Maven installation required
- **Git 2.30+**

### Building and Running Any Project
Every project builds, tests, and packages standalone inside its own directory:

```bash
# Navigate to a project directory
cd 01-Beginner/01-Grade-Calculator

# Clean build, compile with -Xlint:all, run JUnit 5 tests, package JAR, and generate JaCoCo report
./mvnw -B -ntp clean verify

# Optional: run static quality checks (Checkstyle + SpotBugs)
./mvnw -B -ntp clean verify -Pquality

# Run the packaged application
java -jar target/grade-calculator-1.0.0.jar
```

On Windows PowerShell:
```powershell
cd 01-Beginner\01-Grade-Calculator
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp clean verify -Pquality
java -jar target\grade-calculator-1.0.0.jar
```

---

## 📖 In-Depth Documentation

Detailed repository guides live in `docs/`:
- [Java Setup Guide](docs/java-setup-guide.md) — Installing JDK 21 LTS, configuring `JAVA_HOME`, and verifying the toolchain.
- [Development Environment](docs/development-environment.md) — Configuring IntelliJ IDEA, VS Code, Maven Wrapper, and debugging.
- [Project Execution Guide](docs/project-execution-guide.md) — Running builds, `-Pquality` checks, JaCoCo reports, and packaged JARs.
- [Java Coding Standards](docs/coding-standards.md) — Java 21 conventions, records, immutability, error handling, and concurrency rules.
- [Dependency Management](docs/dependency-management.md) — JDK-first philosophy, Maven Wrapper, pinned versions, and native libraries.
- [Contributing Guide](docs/contributing.md) — Independence rules, quality gates, and progress tracking workflow.
- [Progress Tracker](PROGRESS.md) — Real-time implementation, build, test, and verification status of all 60 projects.
