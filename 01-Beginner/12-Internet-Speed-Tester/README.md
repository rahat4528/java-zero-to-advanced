# 12-Internet-Speed-Tester

A Java 21 console speed tester measuring HTTP latency statistics (min, average, max, RFC-3550-style jitter) and download throughput (`Mbps`) with CSV history tracking and an offline `--mock` mode.

---

## 1. Overview
**12-Internet-Speed-Tester** probes latency via HTTP `HEAD` requests and measures timed byte-stream downloads using Java's `java.net.http.HttpClient` behind an `HttpGateway` interface (`JdkHttpGateway` for live HTTP, `FakeHttpGateway` for offline `--mock` execution and deterministic testing). Results are formatted in `Mbps = bytes * 8 / seconds / 1e6` and appended to `history.csv`.

---

## 2. Problem Statement
Measuring network speed directly against raw sockets or inline `HttpClient` calls inside tests makes builds flaky, untestable offline, and vulnerable to divide-by-zero bugs when downloads fail or finish in zero bytes. Isolating I/O behind `HttpGateway` cleanly separates throughput arithmetic from network transport.

---

## 3. Objectives
- Measure 5 HTTP `HEAD` latency probes (min, average, max, and mean inter-probe jitter).
- Stream download bytes with progress updates capped by a configurable max duration (`10` seconds default).
- Load endpoint and timeout settings from `config.properties` (with classpath fallback defaults).
- Support an offline `--mock` mode and deterministic JUnit tests for failures, timeouts, and zero-byte downloads.

---

## 4. Features
- **Latency & Jitter Probes**: Computes min, average, max, and jitter across configurable probe counts (`ping.count=5`).
- **Download Throughput & Progress**: Streams response bytes up to `download.max.seconds` and avoids divide-by-zero on empty responses.
- **CSV History Persistence**: Appends mode, URLs, latency summary, bytes transferred, elapsed seconds, and Mbps to `history.csv`.
- **Configurable Gateway (`--mock`, `--config`, `--history`)**: Swaps `JdkHttpGateway` for `FakeHttpGateway` in offline environments.

---

## 5. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — `Config`, `LatencyStats`, `LatencyProbeResult`, `DownloadOutcome`, `SpeedTestReport` records.
- **Core APIs**: `java.net.http.HttpClient`, `java.nio.file.Files`, `java.time.Clock`, `java.util.Properties` — standard JDK only.
- **Testing & Quality**: JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google-style Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Database Required**: No (local `history.csv`).
- **Internet / External Service Required**: Optional (`--mock` runs offline; live mode queries endpoints configured in `src/main/resources/config.properties`).

---

## 6. Folder Structure
```text
12-Internet-Speed-Tester/
├── config/checkstyle.xml
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/
    │   ├── java/dev/javaprojects/speedtest/
    │   │   ├── Config.java
    │   │   ├── FakeHttpGateway.java
    │   │   ├── HistoryStore.java
    │   │   ├── HttpGateway.java
    │   │   ├── JdkHttpGateway.java
    │   │   ├── Main.java
    │   │   ├── SpeedCalculator.java
    │   │   ├── SpeedTestException.java
    │   │   └── SpeedTestRunner.java
    │   └── resources/
    │       └── config.properties
    └── test/java/dev/javaprojects/speedtest/
        └── SpeedTesterTest.java
```

---

## 7. Prerequisites
- **JDK 21+** (`java` and `javac`)
- Internet access only for live mode (offline `--mock` mode needs no network)
- No database required

---

## 8. Build and Run

### Windows (PowerShell / CMD)
```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp clean verify -Pquality
java -jar target\internet-speed-tester-1.0.0.jar --mock
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/internet-speed-tester-1.0.0.jar --mock
```

---

## 9. Testing Instructions
```bash
./mvnw -B -ntp clean verify -Pquality
```
JaCoCo line coverage: `138/205` lines (`67.3%`) across all non-`Main` classes; excluding the unexecuted live network adapter `JdkHttpGateway` (`0/45`), offline logic/runner/store/config coverage is `138/160` lines (`86.3%`).

---

## 10. Demo Evidence
Captured from running `java -jar target\internet-speed-tester-1.0.0.jar --mock`:

```text
=== Internet Speed Tester (MOCK) ===
Ping URL    : https://speed.cloudflare.com/__down?bytes=0
Download URL: https://speed.cloudflare.com/__down?bytes=5000000
Downloaded 2000000 bytes (0.50 s)...
Latency (ms): min=11.00, avg=13.00, max=15.00, jitter=2.75
Download    : 2000000 bytes in 0.500 s -> 32.000 Mbps
Appended result to: O:\project 03\java-zero-to-advanced\01-Beginner\12-Internet-Speed-Tester\history.csv
```

---

## 11. Known Limitations
- Live network probes via `JdkHttpGateway` against external endpoints are not exercised in automated unit tests to keep builds fast and offline-safe.
- Default URLs target public speed-test endpoints (`speed.cloudflare.com`), whose availability and throughput vary with external connectivity.

---

## 12. Testing Status
- **Built**: Yes (`maven.compiler.release=21` compiled with `JBR-25.0.2`, `-Xlint:all -Werror`, zero warnings; Checkstyle + SpotBugs `-Pquality` passed with 0 findings).
- **Run**: Yes (offline `--mock` execution verified end-to-end with latency summary, `32.000 Mbps` download throughput, and CSV history append).
- **Tested**: 4 / 4 JUnit 5 tests passed (0 failed, 0 skipped).
- **Unverified**: Live HTTP requests over the public internet via `JdkHttpGateway` (not run against an external server during verification).
