# 13-Cloud-Storage-App

A multi-tenant Java 21 HTTP cloud storage server (`cloudd`) and parallel upload CLI (`cloudctl`) built on JDK `com.sun.net.httpserver.HttpServer`, SQLite (`sqlite-jdbc`), and Bouncy Castle Argon2id, featuring 256-bit SHA-256-hashed bearer tokens, atomic storage quotas, resumable/parallel chunked uploads verified by `X-Chunk-SHA256`, `Range` byte downloads (`206`), expiring/passphrase-protected share links, IDOR isolation, and path-traversal protection.

---

## 1. Overview & Architecture
**13-Cloud-Storage-App** binds daemon routing (`CloudServer`), CLI automation (`CloudClient`), Argon2id + bearer session security (`AuthService`), tenant path/root sanitization (`QuotaAndPathGuard`), SQLite schema migrations (`Database`), and chunked/ranged blob orchestration (`StorageService`) inside one self-contained shaded JAR. See [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) for route specifications and security guarantees.

---

## 2. Problem Statement
Homegrown HTTP file servers frequently store plaintext bearer tokens in databases, suffer race conditions during quota checks across simultaneous uploads, leak files across tenants via IDOR (`/api/files/{otherId}`), accept `../` path escapes, or lose partial multi-part uploads upon network drops.

---

## 3. Objectives
- Hash tenant passwords with Bouncy Castle Argon2id (`64 MiB`, `3` iterations in production) and store only `SHA-256(token)` hashes of 256-bit CSPRNG bearer tokens.
- Enforce per-tenant quotas inside SQLite `BEGIN IMMEDIATE` transactions accounting for both committed bytes and active open upload sessions (`413 Payload Too Large`).
- Support multi-threaded chunked parallel uploads verified via per-chunk `X-Chunk-SHA256` headers plus chunk progress resumption (`GET /api/uploads/{id}/chunks`).
- Serve byte-range downloads (`206 Partial Content` + `Content-Range` + `ETag`) while blocking cross-tenant IDOR (`403 Forbidden`) and path traversal (`400 Bad Request`).
- Issue expiring, optionally Argon2id-passphrase-protected share tokens (`/s/{token}`) checked against an injected UTC `Clock`.

---

## 4. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — virtual-thread `HttpServer`, `java.net.http.HttpClient`, `FileChannel` positional reads, `CompletableFuture`, records.
- **Database**: `org.xerial:sqlite-jdbc:3.54.1.0` (FK ON, WAL mode, 5s busy timeout, `PRAGMA user_version = 1`).
- **Cryptography & Serialization**: Bouncy Castle `org.bouncycastle:bcprov-jdk18on:1.87` (`Argon2BytesGenerator`) + Jackson `2.23.0`.
- **Packaging & Quality**: `maven-shade-plugin` (`3.6.2`), JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Internet / External Service Required**: No (`--demo` and tests spin up ephemeral loopback `127.0.0.1` servers).

---

## 5. Folder Structure
```text
13-Cloud-Storage-App/
├── config/checkstyle.xml
├── docs/ARCHITECTURE.md
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/java/dev/javaprojects/cloudstorage/
    │   ├── AuthService.java
    │   ├── CloudClient.java
    │   ├── CloudException.java
    │   ├── CloudServer.java
    │   ├── Database.java
    │   ├── Main.java
    │   ├── QuotaAndPathGuard.java
    │   └── StorageService.java
    └── test/java/dev/javaprojects/cloudstorage/
        └── CloudStorageTest.java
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
java -jar target\cloud-storage-app-1.0.0.jar --demo
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/cloud-storage-app-1.0.0.jar --demo
```

---

## 8. How to Use
- Start the storage daemon on localhost:
  - `java -jar target/cloud-storage-app-1.0.0.jar cloudd --port 8080 --data-dir cloud-data`
- Register a tenant & parallel-upload a file (`--pass-env` reads password cleanly from an environment variable):
  - `java -jar target/cloud-storage-app-1.0.0.jar cloudctl register --url http://127.0.0.1:8080 --user alice --pass-env CLOUD_PASS`
  - `java -jar target/cloud-storage-app-1.0.0.jar cloudctl upload --url http://127.0.0.1:8080 --user alice --pass-env CLOUD_PASS --file report.pdf --remote docs/report.pdf`
- Run automated self-contained demo (`cloudd` + parallel chunks + Range `206` + IDOR block + share link):
  - `java -jar target/cloud-storage-app-1.0.0.jar --demo`

---

## 9. Sample Output (`--demo`)
```text
UploadedBytes=40000 RangeStatus=206 IdorBlocked=true ShareStatus=200
```

---

## 10. Testing Instructions
```bash
./mvnw -B -ntp clean verify -Pquality
```
`CloudStorageTest` executes `2/2` end-to-end tests (`0` failures, `0` skipped), Checkstyle passes with `0` violations, and SpotBugs reports `0` bugs. JaCoCo line coverage across all non-`Main` classes (`StorageService`, `AuthService`, `CloudServer`, `CloudClient`, `QuotaAndPathGuard`, `Database`, `CloudException`) is `702/825` (`85.1%`). Covered scenarios include 4-thread parallel chunk upload + `X-Chunk-SHA256` validation, interrupted chunked upload resumption & premature `409` commit refusal, quota overflow enforcement (`413`), HTTP `Range` (`206`) slicing, expiring & passphrase-gated share links (`401 -> 200 -> 410`), cross-tenant IDOR (`403`) enforcement, and `../` / backslash / drive traversal filtering (`400`).

---

## 11. Known Limitations & Engineering Decisions
- **Local HTTP Binding**: `cloudd` binds `127.0.0.1` over HTTP for LAN/localhost evaluation; front with TLS (reverse proxy or keystore-configured `HttpsServer`) before internet deployment.
- **Uncommitted Session Reclaim**: Reserved quota from abandoned `OPEN` upload sessions frees upon session deletion/cleanup.
