# 12-YouTube-Video-Downloader

> [!IMPORTANT]
> **Legal & Terms Compliance Notice**: **12-YouTube-Video-Downloader** is an educational **general-purpose HTTP/HTTPS resumable and segmented file downloader** built exclusively on standard JDK `java.net.http.HttpClient`. It **never** decrypts protected media streams, circumvents DRM, extracts proprietary signatures, or scrapes site APIs in violation of platform Terms of Service. Use it strictly for authorized direct unencrypted URLs.

A Java 21 multi-segment HTTP/HTTPS downloader featuring `HEAD` metadata resolution (`SourceResolver`), `.part` + `.part.meta` resume checkpointing, validator (`ETag` / `Last-Modified`) reset detection, positional multi-threaded `Range` writing (`FileChannel`), exponential backoff with seeded jitter (`RetryPolicy`), traversal/reserved-name hardening (`SafeFilename`), SHA-256 `.failed` quarantine, a persisted JSON queue (`DownloadQueueStore`), and a Swing UI.

---

## 1. Overview & Architecture
**12-YouTube-Video-Downloader** separates direct URL policy enforcement (`SourceResolver`), resilient filename sanitization (`SafeFilename`), retry timing (`RetryPolicy`), positional segmented I/O (`DownloadEngine`), and JSON persistence (`PartMetadata`, `DownloadQueueStore`) from the Swing manager (`DownloaderFrame`). See [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) for resume flow diagrams and legal boundaries.

---

## 2. Problem Statement
Ad-hoc file downloaders overwrite partially transferred buffers after drops, trust raw `Content-Disposition` paths containing `../` or Windows reserved names (`CON`, `NUL`), stall without jittered backoff on transient `503`/`429` responses, or silently leave corrupted payloads at final destination paths when checksums mismatch.

---

## 3. Objectives
- Enforce direct unencrypted `http://` / `https://` targets cleanly while explicitly refusing encrypted/DRM manifests (`.mpd`, `.m3u8`, Widevine/FairPlay/PlayReady indicators).
- Sanitize target filenames (`SafeFilename`) against directory traversal, control bytes, illegal filesystem punctuation, and Windows reserved device names.
- Persist `.part` data alongside `.part.meta` JSON slice cursors so cancelled/crashed downloads resume via `Range: bytes=...` when `ETag`/`Last-Modified` validators remain intact (or fall back safely to byte `0`).
- Execute multi-segment parallel downloads across bounded worker pools using positional `FileChannel.write(...)` and exponential backoff + jitter (`RetryPolicy`).
- Verify completed SHA-256 digests and move mismatched downloads into `<filename>.failed` instead of overwriting valid files.

---

## 4. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — `java.net.http.HttpClient`, positional NIO `FileChannel`, `RandomGenerator`, records, `ExecutorService`.
- **Serialization**: Jackson (`jackson-databind` `2.23.0`) for `.part.meta` and `queue.json` persistence.
- **UI**: Swing (`DownloaderFrame` with legal notice banner, live progress table, pause/resume controls, and `SwingWorker`).
- **Packaging & Quality**: `maven-shade-plugin` (`3.6.2`), JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Internet / External Service Required**: Optional when downloading external authorized URLs (`--demo` and all tests use ephemeral local `com.sun.net.httpserver.HttpServer`).

---

## 5. Folder Structure
```text
12-YouTube-Video-Downloader/
├── config/checkstyle.xml
├── docs/ARCHITECTURE.md
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/java/dev/javaprojects/downloader/
    │   ├── DownloadEngine.java
    │   ├── DownloadException.java
    │   ├── DownloadQueueStore.java
    │   ├── DownloaderFrame.java
    │   ├── Main.java
    │   ├── PartMetadata.java
    │   ├── RetryPolicy.java
    │   ├── SafeFilename.java
    │   └── SourceResolver.java
    └── test/java/dev/javaprojects/downloader/
        └── DownloaderTest.java
```

---

## 6. Prerequisites
- **JDK 21+** (`java` and `javac`)
- Desktop display for Swing `DownloaderFrame` (`--demo`, CLI `download`, and all tests run headlessly)

---

## 7. Build and Run

### Windows (PowerShell / CMD)
```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp clean verify -Pquality
java -jar target\youtube-video-downloader-1.0.0.jar
java -jar target\youtube-video-downloader-1.0.0.jar --demo
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/youtube-video-downloader-1.0.0.jar
java -jar target/youtube-video-downloader-1.0.0.jar --demo
```

---

## 8. How to Use
- Launch the Swing Download Queue Manager:
  - `java -jar target/youtube-video-downloader-1.0.0.jar`
- Download an authorized direct file from CLI with 4 parallel Range segments and optional SHA-256 check:
  - `java -jar target/youtube-video-downloader-1.0.0.jar download --url https://example.org/file.bin --out downloads --segments 4 --sha256 <hex>`
- Run the automated loopback `HttpServer` segmented download + SHA-256 demo:
  - `java -jar target/youtube-video-downloader-1.0.0.jar --demo`

---

## 9. Sample Output (`--demo`)
```text
NOTE: General HTTP/HTTPS direct downloader only (no DRM circumvention).
Segmented=true DownloadedBytes=131072 ShaMatch=true
```

---

## 10. Testing Instructions
```bash
./mvnw -B -ntp clean verify -Pquality
```
`DownloaderTest` executes `4/4` tests (`0` failures, `0` skipped), Checkstyle passes with `0` violations, and SpotBugs reports `0` bugs. JaCoCo line coverage across core transfer/queue classes (`DownloadEngine`, `SourceResolver`, `PartMetadata`, `DownloadQueueStore`, `SafeFilename`, `RetryPolicy`, `DownloadException`) is `317/378` (`83.9%`), and `365/480` (`76.0%`) across all non-`Main` classes including Swing `DownloaderFrame`. Verified scenarios include path-traversal & Windows reserved-name sanitization (`CON.txt`, `NUL`, `..`), simulated mid-stream interruption + `.part`/`.part.meta` resume, parallel segmented Range transfer recovering cleanly from `503` transient errors via backoff+jitter, `.failed` quarantine on SHA-256 mismatch, persisted `queue.json` round-trip, `.mpd` DRM refusal, and Swing EDT frame disposal.

---

## 11. Known Limitations & Engineering Decisions
- **Direct HTTP Files Only**: No HTML scraping or platform-specific signature decryption exists; sites using tokenized streaming manifests require authorized direct media URLs.
- **Range Fallback**: Servers returning `200 OK` instead of `206 Partial Content` or omitting `Accept-Ranges: bytes` trigger a clean single-stream fallback from offset `0`.
