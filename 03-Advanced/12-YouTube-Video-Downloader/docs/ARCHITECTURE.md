# Architecture — 12-YouTube-Video-Downloader

> [!IMPORTANT]
> **Legal & Compliance Notice**: This application is a general-purpose **HTTP/HTTPS resumable and segmented file downloader** built purely with Java 21 `java.net.http.HttpClient`. It **never** decrypts protected streams, circumvents DRM, scrapes proprietary signatures, or bypasses platform access controls/Terms of Service. Only download direct unencrypted URLs that you own or have explicit legal permission to download.

---

## 1. Overview & Components

| Class | Responsibility |
| --- | --- |
| `DownloadException` | Domain runtime exception covering URL validation, HTTP retries exhausted, Range mismatch, SHA-256 corruption, and I/O errors. |
| `SafeFilename` | Strips path traversal segments, slashes, control chars, Windows reserved names (`CON`, `NUL`, `COM1`, ...), and trailing dots/spaces. |
| `SourceResolver` | Interface resolving direct unencrypted HTTP(S) targets (`HEAD` metadata: `Content-Length`, `Accept-Ranges`, `ETag`, `Last-Modified`, `Content-Disposition`) while explicitly rejecting DRM/encrypted manifest URLs. |
| `PartMetadata` | Jackson-persisted `.part.meta` state tracking validator (`ETag`/`Last-Modified`), segment byte cursors, and expected SHA-256. |
| `RetryPolicy` | Exponential backoff + seeded jitter (`RandomGenerator`) cleanly handling transient 5xx/429/socket timeouts. |
| `DownloadEngine` | Performs single-stream resume or multi-segment parallel HTTP `Range` downloads via `FileChannel` positional writes, `.part`/`.part.meta` checkpointing, and `.failed` quarantine on SHA-256 mismatch. |
| `DownloadQueueStore` | Persists download tasks (`QUEUED`, `RUNNING`, `PAUSED`, `COMPLETED`, `FAILED`) cleanly into UTF-8 `queue.json`. |
| `DownloaderFrame` | Swing queue manager with prominent legal notice banner, live progress table, pause/resume controls, and background `SwingWorker` coordination. |

---

## 2. Data & Resume Flow
```text
URL ──▶ SourceResolver.resolve() [http/https only; reject DRM]
          │  HEAD: length, Accept-Ranges, ETag, Content-Disposition
          ▼
     Load or create <file>.part + <file>.part.meta
          ├─▶ Validator mismatch (ETag changed) or 200 OK instead of 206 -> reset to byte 0
          ├─▶ Multi-segment Range GETs ("bytes=start-end") -> positional FileChannel.write()
          └─▶ Finalize: compute SHA-256
                ├─▶ Match (or unset) -> move <file>.part to <file>, delete .part.meta
                └─▶ Mismatch ──────────▶ move <file>.part to <file>.failed, fail cleanly
```

---

## 3. Threading & Error Strategy
- `DownloadEngine` uses a scoped fixed thread pool (`ExecutorService`) for segmented byte-range workers, closing cleanly via `shutdown` / `awaitTermination`.
- Transient network exceptions or `429`/`5xx` responses trigger bounded retries with exponential backoff + jitter; unrecoverable mismatches reset cleanly or quarantine corrupted bytes under `.failed`.

---

## 4. Known Limitations
- Because no third-party site extractors or DRM decryption libraries are bundled, video hosting pages without direct unencrypted HTTP media links require the direct authorized file URL.
- Segmented parallel downloads fall back gracefully to single-stream download whenever servers omit `Content-Length` or `Accept-Ranges: bytes`.
