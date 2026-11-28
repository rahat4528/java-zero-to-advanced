# Architecture — 13-Cloud-Storage-App

## 1. Overview & Goals
**13-Cloud-Storage-App** delivers both a multi-tenant HTTP/optional-HTTPS storage server (`cloudd`) built on JDK `com.sun.net.httpserver.HttpServer` + SQLite (`sqlite-jdbc`) + Bouncy Castle Argon2id, and an HTTP client CLI (`cloudctl`) packaged in the same shaded JAR. It implements 256-bit SHA-256-hashed bearer tokens, per-user storage quotas, chunked/resumable/parallel upload sessions with `Content-SHA256` verification, HTTP `Range` downloads, expiring/passphrase-protected share links, path-traversal blocking, and IDOR isolation.

---

## 2. Core Components

| Class | Responsibility |
| --- | --- |
| `CloudException` | Domain exception carrying HTTP status codes (`400`, `401`, `403`, `404`, `409`, `413`, `416`) and CLI exit codes. |
| `Database` | SQLite storage schema (`users`, `sessions`, `files`, `upload_sessions`, `upload_chunks`, `share_links`) enforcing FK, WAL mode, busy timeout, and `PRAGMA user_version = 1`. |
| `AuthService` | Argon2id password hashing + 256-bit `SecureRandom` bearer tokens hashed via `SHA-256` before persistence (`MessageDigest.isEqual`). |
| `QuotaAndPathGuard` | Strict virtual-path canonicalization blocking `..`, control chars, NUL bytes, and transactional quota reservation against concurrent races. |
| `StorageService` | Manages content-addressed / chunk-assembled blob storage, resumable chunked uploads with per-chunk `X-Content-SHA256`, `Range` streaming, and expiring/passphrase share tokens. |
| `CloudServer` | `com.sun.net.httpserver.HttpServer` (with optional `HttpsServer` TLS PKCS#12 keystore config) using bounded virtual-thread/pool handlers. |
| `CloudClient` | `java.net.http.HttpClient` CLI driver (`cloudctl`) performing parallel chunk uploads (`CompletableFuture`), chunk resume, `Range` downloads, and share operations. |

---

## 3. Protocol & Concurrency Model
```text
POST /api/auth/register | /api/auth/login -> 256-bit token (only SHA-256 stored in DB)
POST /api/uploads/init {path, totalBytes, chunkSize} -> reserves quota atomically -> uploadId
PUT  /api/uploads/{id}/chunks/{idx} + Header X-Chunk-SHA256 -> verifies digest, records chunk bitmap
POST /api/uploads/{id}/commit -> re-verifies all chunks assembled, hashes blob, moves atomically
GET  /api/files/{id}/download [Range: bytes=s-e] -> enforces ownerId == session.userId (IDOR guard) -> 206/200
POST /api/shares {fileId, expiresInSec, optionalPassphrase} -> creates share token
GET  /s/{token} [Header X-Share-Passphrase] -> checks expiry & Argon2id passphrase -> serves file
```

---

## 4. Security & Quota Strategy
- **IDOR Prevention**: Every `/api/files/*` and `/api/uploads/*` query filters strictly by `owner_user_id = ?`, returning `404`/`403` to other tenants regardless of valid file IDs.
- **Path Traversal Prevention**: Logical object paths validate against `..`, backslashes, root escapes, and verify resolved physical paths reside strictly under configured storage root (`normalized.startsWith(root)`).
- **Bearer Tokens**: Tokens carry 256 bits of CSPRNG entropy (`Base64Url`), while the server persists only `SHA-256(token)`.

---

## 5. Known Limitations
- Default daemon binds plaintext HTTP on `127.0.0.1` for local/LAN usage unless `--tls-keystore` + `CLOUD_TLS_PASS` env var enable `HttpsServer`.
- Deleted upload sessions reclaim reserved quota synchronously; crashed abandoned uploads require explicit cleanup or TTL expiration.
