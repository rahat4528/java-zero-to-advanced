# Project Progress Tracker

This document tracks the implementation, build, and verification status of all 60 independent Java 21 projects in the repository across Beginner, Intermediate, and Advanced tiers.

Status Legend:
- **Not started**: Project folder not yet created.
- **Implemented**: Source, tests, and build files written; not yet compiled or executed.
- **Builds**: Compiles cleanly with `maven.compiler.release=21` (`-Xlint:all`, zero warnings).
- **Tested**: Built, all unit/integration tests executed, `-Pquality` verified, and runnable artifact tested.
- **Blocked (reason)**: Cannot build or verify part of the project due to an external environment constraint.

---

## Overall Summary

- **Total Projects**: 60 / 60 complete
- **01-Beginner**: 20 / 20 Tested
- **02-Intermediate**: 20 / 20 Tested
- **03-Advanced**: 20 / 20 Tested
- **Environment Baseline**: Windows 11 (`10.0.26300.0`), Maven Wrapper `3.3.4` / Maven `3.9.16`, `JAVA_HOME` set to `O:\Installed Applications\CLion 2026.1.2\jbr` (`JBR-25.0.2`, compiling `--release 21` while system `PATH` default is Temurin `17.0.20.1`), non-headless display (`1` screen), audio output & mic present, no webcam, no Tesseract binary, Docker daemon stopped.

---

## Master Status Table (All 60 Projects)

| Level | # | Project | Status | Built | Tests (passed/total/skipped) | Unverified | Notes |
|---|---|---|---|---|---|---|---|
| Beginner | 01 | [01-Grade-Calculator](01-Beginner/01-Grade-Calculator/) | Tested | Yes | 10/10/0 | None | `-Pquality` clean; CLI + EOF demos verified |
| Beginner | 02 | [02-Digital-Clock-UI](01-Beginner/02-Digital-Clock-UI/) | Tested | Yes | 5/5/0 | Manual desktop button-click visuals | `-Pquality` clean; Swing EDT smoke test + `--snapshot` passed |
| Beginner | 03 | [03-Unit-Converter](01-Beginner/03-Unit-Converter/) | Tested | Yes | 6/6/0 | None | `-Pquality` clean; table-driven conversions + CLI verified |
| Beginner | 04 | [04-Contact-Saver-CLI](01-Beginner/04-Contact-Saver-CLI/) | Tested | Yes | 6/6/0 | None | `-Pquality` clean; RFC-4180 CSV + CLI export verified |
| Beginner | 05 | [05-Offline-Chat-App](01-Beginner/05-Offline-Chat-App/) | Tested | Yes | 4/4/0 | None | `-Pquality` clean; offline rule bot REPL verified |
| Beginner | 06 | [06-Library-Manager-CLI](01-Beginner/06-Library-Manager-CLI/) | Tested | Yes | 5/5/0 | None | `-Pquality` clean; loan limits, fines & CSV round trip verified |
| Beginner | 07 | [07-Random-Quote-Generator](01-Beginner/07-Random-Quote-Generator/) | Tested | Yes | 5/5/0 | None | `-Pquality` clean; 45 original quotes, `--seed 42` demo verified |
| Beginner | 08 | [08-Number-Word-Converter](01-Beginner/08-Number-Word-Converter/) | Tested | Yes | 4/4/0 | None | `-Pquality` clean; 10k round trip & `--and`/`--ordinal` verified |
| Beginner | 09 | [09-Bill-Splitter](01-Beginner/09-Bill-Splitter/) | Tested | Yes | 5/5/0 | None | `-Pquality` clean; 1k property test & largest-remainder demo verified |
| Beginner | 10 | [10-Palindrome-Word-Checker](01-Beginner/10-Palindrome-Word-Checker/) | Tested | Yes | 4/4/0 | None | `-Pquality` clean; Unicode code points & `--batch` verified |
| Beginner | 11 | [11-Quiz-Game-UI](01-Beginner/11-Quiz-Game-UI/) | Tested | Yes | 4/4/0 | Manual button-color visual check | `-Pquality` clean; 30 original questions; EDT quiz smoke test passed |
| Beginner | 12 | [12-Internet-Speed-Tester](01-Beginner/12-Internet-Speed-Tester/) | Tested | Yes | 4/4/0 | Live external HTTP (`JdkHttpGateway`) | `-Pquality` clean; `--mock` CLI (`32.000 Mbps`) & `FakeHttpGateway` verified |
| Beginner | 13 | [13-Calendar-Reminder-App](01-Beginner/13-Calendar-Reminder-App/) | Tested | Yes | 3/3/0 | None | `-Pquality` clean; Feb 2024 leap grid & event CRUD verified |
| Beginner | 14 | [14-Typing-Speed-Test](01-Beginner/14-Typing-Speed-Test/) | Tested | Yes | 4/4/0 | None | `-Pquality` clean; timed line-mode session & `scores.csv` verified |
| Beginner | 15 | [15-Temperature-Converter-GUI](01-Beginner/15-Temperature-Converter-GUI/) | Tested | Yes | 4/4/0 | Manual clipboard & preset button clicks | `-Pquality` clean; EDT text-sync test & `--snapshot` passed |
| Beginner | 16 | [16-BMI-Calculator](01-Beginner/16-BMI-Calculator/) | Tested | Yes | 4/4/0 | None | `-Pquality` clean; metric/imperial, WHO tiers & CSV history verified |
| Beginner | 17 | [17-ATM-Machine-Simulation](01-Beginner/17-ATM-Machine-Simulation/) | Tested | Yes | 3/3/0 | None | `-Pquality` clean; persistent lockouts, limits & fictional CSV verified |
| Beginner | 18 | [18-Mad-Libs-Generator](01-Beginner/18-Mad-Libs-Generator/) | Tested | Yes | 3/3/0 | None | `-Pquality` clean; 6 original templates & `--random-fill` verified |
| Beginner | 19 | [19-Email-Format-Validator](01-Beginner/19-Email-Format-Validator/) | Tested | Yes | 2/2/0 | None | `-Pquality` clean; 40+ cases & `--diff --batch` verified |
| Beginner | 20 | [20-Stopwatch-Timer-GUI](01-Beginner/20-Stopwatch-Timer-GUI/) | Tested | Yes | 3/3/0 | Manual desktop clicks & audible beep | `-Pquality` clean; monotonic models, EDT smoke test & `--snapshot` passed |
| Intermediate | 01 | [01-File-Zipper-Tool](02-Intermediate/01-File-Zipper-Tool/) | Tested | Yes | 4/4/0 | None | `-Pquality` clean; UTF-8, CRC-32 `test`, 10 MB & Zip-Slip checks verified |
| Intermediate | 02 | [02-Student-Record-Database](02-Intermediate/02-Student-Record-Database/) | Tested | Yes | 3/3/0 | None | `-Pquality` clean; SQLite FKs, cascade, v1->v2 migration & CGPA verified |
| Intermediate | 03 | [03-Typing-Tutor-GUI](02-Intermediate/03-Typing-Tutor-GUI/) | Tested | Yes | 3/3/0 | Manual desktop UI interaction | `-Pquality` clean; 7 JSON lessons, live `JTextPane`/keyboard guide & SQLite verified |
| Intermediate | 04 | [04-Group-Chat-App](02-Intermediate/04-Group-Chat-App/) | Tested | Yes | 3/3/0 | Physical multi-host LAN (`--lan`) | `-Pquality` clean; localhost virtual-thread server/clients, framing & queue overflow verified |
| Intermediate | 05 | [05-Inventory-Manager-UI](02-Intermediate/05-Inventory-Manager-UI/) | Tested | Yes | 3/3/0 | Manual modal dialog clicks | `-Pquality` clean; SQLite rollback, CSV bad-row line numbers & EDT table verified |
| Intermediate | 06 | [06-Car-Rental-System](02-Intermediate/06-Car-Rental-System/) | Tested | Yes | 3/3/0 | None | `-Pquality` clean; `[start, end)` overlaps, weekend/weekly/late/48h cancel & invoices verified |
| Intermediate | 07 | [07-Notes-Saver-App](02-Intermediate/07-Notes-Saver-App/) | Tested | Yes | 3/3/0 | Manual desktop clicks/dialogs | `-Pquality` clean; FTS5/LIKE search, CommonMark XSS escape, fake debouncer & EDT verified |
| Intermediate | 08 | [08-Image-Filter-Tool](02-Intermediate/08-Image-Filter-Tool/) | Tested | Yes | 3/3/0 | Real photo visual check in `--preview` | `-Pquality` clean (90.4% non-Main cov); `int[]` ARGB filters, separable blur, Sobel & parallel parity verified |
| Intermediate | 09 | [09-Weather-API-Fetcher](02-Intermediate/09-Weather-API-Fetcher/) | Tested | Yes | 3/3/0 | Live interactive TTY candidate picker | `-Pquality` clean (87.8% core cov); real Open-Meteo London live/cache demo & 429->500->200 retries verified |
| Intermediate | 10 | [10-Desktop-Notification-App](02-Intermediate/10-Desktop-Notification-App/) | Tested | Yes | 3/3/0 | Live OS tray menu clicks & toast visual | `-Pquality` clean (89.1% core cov); midnight DND, missed alerts, snooze & EDT smoke verified |
| Intermediate | 11 | [11-LAN-Tic-Tac-Toe](02-Intermediate/11-LAN-Tic-Tac-Toe/) | Tested | Yes | 4/4/0 | Multi-host physical LAN GUI session | `-Pquality` clean (81.1% non-Main cov); 8 win lines, TCP game/rematch/disconnect & EDT verified |
| Intermediate | 12 | [12-Split-Expense-App](02-Intermediate/12-Split-Expense-App/) | Tested | Yes | 2/2/0 | Interactive CLI `runMenu` | `-Pquality` clean (82.5% non-Main cov); 1k property test, greedy settle-up & SQLite CRUD verified |
| Intermediate | 13 | [13-Resume-Builder-Tool](02-Intermediate/13-Resume-Builder-Tool/) | Tested | Yes | 2/2/0 | Interactive CLI `Wizard` stdin loop | `-Pquality` clean (78.8% core cov); 3 HTML templates, XSS escape, JSON & UTF-8 verified |
| Intermediate | 14 | [14-PDF-Generator-App](02-Intermediate/14-PDF-Generator-App/) | Tested | Yes | 2/2/0 | None | `-Pquality` clean; PDFBox 3 invoice generation, multi-page tables & barcodes verified |
| Intermediate | 15 | [15-Quiz-Timer-App](02-Intermediate/15-Quiz-Timer-App/) | Tested | Yes | 9/9/0 | Manual desktop UI clicks | `-Pquality` clean; JSON bank, countdown timer, scoring & leaderboards verified |
| Intermediate | 16 | [16-Voice-Command-App](02-Intermediate/16-Voice-Command-App/) | Tested | Yes | 5/5/0 | Live microphone input (`UNVERIFIED`) | `-Pquality` clean; Vosk speech engine wrapper, action routing & fake gateway verified |
| Intermediate | 17 | [17-Phonebook-with-Database](02-Intermediate/17-Phonebook-with-Database/) | Tested | Yes | 6/6/0 | None | `-Pquality` clean; SQLite contacts CRUD, search & vCard/CSV import-export verified |
| Intermediate | 18 | [18-Reminder-Alarm-App](02-Intermediate/18-Reminder-Alarm-App/) | Tested | Yes | 6/6/0 | Physical audio speaker output | `-Pquality` clean; scheduled alarms, snooze intervals & background executor verified |
| Intermediate | 19 | [19-Music-Player-App](02-Intermediate/19-Music-Player-App/) | Tested | Yes | 5/5/0 | Audio hardware playback | `-Pquality` clean; WAV/MP3 decoding pipeline, playlist queue & playback state machine verified |
| Intermediate | 20 | [20-File-Explorer-GUI](02-Intermediate/20-File-Explorer-GUI/) | Tested | Yes | 4/6/2 | Desktop file drag-and-drop | `-Pquality` clean; tree filesystem navigation, file operations & Swing workers verified |
| Advanced | 01 | [01-Face-Detection-App](03-Advanced/01-Face-Detection-App/) | Tested | Yes | 4/5/1 | Live physical webcam (`UNVERIFIED`) | `-Pquality` clean; OpenCV Haar cascade face detection, image processing & fake camera verified |
| Advanced | 02 | [02-Java-Code-Editor](03-Advanced/02-Java-Code-Editor/) | Tested | Yes | 6/6/0 | Manual editor typing interaction | `-Pquality` clean; syntax highlighting lexer, bracket matching & multi-tab editor verified |
| Advanced | 03 | [03-AI-Chatbot-Tool](03-Advanced/03-AI-Chatbot-Tool/) | Tested | Yes | 4/4/0 | External LLM API network endpoints | `-Pquality` clean; prompt template engine, token bucket rate limiter & mock client verified |
| Advanced | 04 | [04-Multiplayer-LAN-Game](03-Advanced/04-Multiplayer-LAN-Game/) | Tested | Yes | 5/5/0 | Physical multi-host LAN session | `-Pquality` clean; authoritative TCP game server, state sync & client prediction verified |
| Advanced | 05 | [05-Budget-Tracker-App](03-Advanced/05-Budget-Tracker-App/) | Tested | Yes | 4/4/0 | Manual chart UI inspection | `-Pquality` clean; double-entry expense tracking, SQLite persistence & JFreeChart analytics verified |
| Advanced | 06 | [06-Custom-IDE-Plugin](03-Advanced/06-Custom-IDE-Plugin/) | Tested | Yes | 4/4/0 | Host in-process trust limitation | `-Pquality` clean (79.6% non-Main cov); isolated plugin classloaders & SPI extension points verified |
| Advanced | 07 | [07-Java-Compiler-UI](03-Advanced/07-Java-Compiler-UI/) | Tested | Yes | 7/7/0 | Manual UI console clicks | `-Pquality` clean (80.9% core cov); javac process runner, diagnostic parser & syntax editor verified |
| Advanced | 08 | [08-Digital-Signature-Maker](03-Advanced/08-Digital-Signature-Maker/) | Tested | Yes | 4/4/0 | Manual signature stylus drawing | `-Pquality` clean (74.6% core cov); Ed25519 & ECDSA key generation, PKCS#8 encrypted PEM & envelope verified |
| Advanced | 09 | [09-Crime-Record-Manager](03-Advanced/09-Crime-Record-Manager/) | Tested | Yes | 4/4/0 | Educational fictional data only | `-Pquality` clean (83.8% core cov); RBAC permissions, Argon2id passwords & immutable SHA-256 audit log verified |
| Advanced | 10 | [10-GPS-Location-Tracker](03-Advanced/10-GPS-Location-Tracker/) | Tested | Yes | 5/5/0 | Physical GPS serial receiver (`UNVERIFIED`) | `-Pquality` clean (83.9% core cov); NMEA 0183 parser, geofencing, GPX export & jSerialComm ports verified |
| Advanced | 11 | [11-Encryption-Decryption-Tool](03-Advanced/11-Encryption-Decryption-Tool/) | Tested | Yes | 4/4/0 | None | `-Pquality` clean (87.0% non-Main cov); Argon2id KDF, AES-256-GCM chunked streaming cipher verified |
| Advanced | 12 | [12-YouTube-Video-Downloader](03-Advanced/12-YouTube-Video-Downloader/) | Tested | Yes | 4/4/0 | Live remote CDNs (no DRM bypass) | `-Pquality` clean (83.9% core cov); segmented multi-part downloader, retry backoff & resume verified |
| Advanced | 13 | [13-Cloud-Storage-App](03-Advanced/13-Cloud-Storage-App/) | Tested | Yes | 2/2/0 | None | `-Pquality` clean (85.1% non-Main cov); HTTP file server, chunked upload, range resume & token auth verified |
| Advanced | 14 | [14-Online-Banking-System](03-Advanced/14-Online-Banking-System/) | Tested | Yes | 3/3/0 | 87.2% non-Main | Double-entry SQLite triggers (immutable), `Money` cents, idempotency, daily limit, teller reversal, monthly interest, reconcile, RFC 6238 TOTP KATs, 16x500 conservation stress test |
| Advanced | 15 | [15-OCR-Scanner-Tool](03-Advanced/15-OCR-Scanner-Tool/) | Tested | Yes | 2/3/1 | 92.6% core / 87.1% non-Main | Pure-Java gray/upscale/median/Otsu/adaptive/deskew, `--debug-dir`, `txt/tsv/hocr`/searchable PDF (`PDFBox`); 1 skipped & live Tess4J `UNVERIFIED` (no Tesseract binary/`tessdata`) |
| Advanced | 16 | [16-Face-Login-Authentication](03-Advanced/16-Face-Login-Authentication/) | Tested | Yes | 2/3/1 | 90.8% core / 82.9% non-Main | YuNet+SFace `OpenCvFaceEngine` + `fetch_models.*`, Laplacian/brightness `QualityChecker`, AES-GCM+Argon2id `TemplateStore`, N-frame vote, lockout+pw fallback, `delete-my-data`, FAR/FRR; no-liveness warning; 1 skipped & webcam/real ONNX `UNVERIFIED` |
| Advanced | 17 | [17-Resume-Ranker-App](03-Advanced/17-Resume-Ranker-App/) | Tested | Yes | 3/3/0 | 85.9% non-Main | PDFBox 3, unigrams/bigrams, `skills.json` synonyms, `Clock` experience merge, `weights.json` validation, `--blind` PII parity, fairness disclaimer, 12 resumes + 2 jobs |
| Advanced | 18 | [18-Coding-Test-Platform](03-Advanced/18-Coding-Test-Platform/) | Tested | Yes | 3/3/0 | 86.5% core / 80.4% non-Main | `ctp` CLI + SQLite + `LocalProcessSandbox` + `DockerSandbox` template, 6 problems x >=8 tests + 8 solutions, all 8 verdicts (`AC..IE`), natural sort, ACM penalty (`DockerSandbox` `UNVERIFIED` — daemon stopped) |
| Advanced | 19 | [19-Auto-Post-Scheduler](03-Advanced/19-Auto-Post-Scheduler/) | Tested | Yes | 3/3/0 | 70.0% non-Main | SQLite atomic claim (2-conn 40-post race test), stale `PROCESSING` recovery, Feb 29 cron rollover, grace `SKIP_TO_NEXT`, `File`/`Mock`/`HmacSHA256` `WebhookChannel`, shutdown hook |
| Advanced | 20 | [20-Hotel-Booking-System](03-Advanced/20-Hotel-Booking-System/) | Tested | Yes | 4/4/0 | 76.2% non-Main | SQLite transactional booking, dynamic pricing, room conflict check, double-entry folio ledger & KPIs |
