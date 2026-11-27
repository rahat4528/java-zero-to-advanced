# 03-AI-Chatbot-Tool

A Java 21 OpenAI-compatible CLI chatbot client featuring incremental Server-Sent Events (`SSE`) streaming via `java.net.http.HttpClient`, exponential backoff honoring HTTP `Retry-After`, secret-redacted logging (`SecretRedactor`), heuristic context-window token trimming preserving system prompt + latest user turn, interactive slash commands (`/new`, `/save`, `/load`, `/system`, `/model`, `/tokens`, `/retry`, `/exit`), graceful `Ctrl+C` response cancellation, and an automatic zero-key `MOCK` backend.

---

## 1. Overview & Architecture
**03-AI-Chatbot-Tool** separates configuration & secret masking (`Config`, `SecretRedactor`), conversation state & token budgeting (`Conversation`, `TokenBudget`), chunk-resilient SSE parsing (`SseParser`), injectable streaming HTTP I/O (`HttpTransport`, `ChatBackend`), and slash-command REPL orchestration (`CommandProcessor`). See [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) for architecture diagrams and the token heuristic documented below.

---

## 2. Problem Statement
CLI LLM wrappers frequently break when SSE chunks split UTF-8 lines or JSON frames mid-token, drop system instructions during naïve conversation truncation, ignore API `Retry-After` rate-limit headers, accidentally leak API bearer keys in debug logs, or fail to start when no API credentials are present.

---

## 3. Objectives
- Stream SSE chat completions via `HttpResponse.BodyHandlers.ofLines()`, parsing split chunk frames cleanly until `[DONE]` (`SseParser`).
- Default seamlessly to `MockChatBackend` with an explicit notice whenever `LLM_API_KEY` is unset; ship `.env.example` without secrets.
- Enforce context token budgets (`ceil(chars / 4) + 4` per turn heuristic) while always keeping the `system` prompt and latest `user` prompt intact (`TokenBudget`).
- Retry `429`/`5xx`/transport failures honoring numeric `Retry-After` headers, cancel in-flight futures on `Ctrl+C`, redact secrets across all logs (`SecretRedactor`), and persist transcripts in JSON.

---

## 4. Features
- **Interactive Slash Commands**: `/new`, `/save <file>`, `/load <file>`, `/system <prompt>`, `/model <id>`, `/tokens`, `/retry`, `/help`, `/exit`.
- **Chunk-Safe SSE Parser (`SseParser`)**: Reconstructs arbitrary fragmented network reads including SSE `: keepalive` comments and trailing frames.
- **Secret Redaction (`SecretRedactor`)**: Scrubs raw keys and `Bearer ...` headers from all error messages and diagnostic logs.
- **Resilient Retry & Cancellation (`HttpChatBackend`)**: Cancels active `CompletableFuture` calls cleanly from JVM shutdown hooks.

---

## 5. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — immutable records (`ChatMessage`, `TranscriptSnapshot`, `Config`, `StreamingResponse`, `TurnOutcome`), switch expressions, text blocks.
- **HTTP Client & JSON**: JDK `java.net.http.HttpClient` + `com.fasterxml.jackson.core:jackson-databind:2.23.0`.
- **Packaging & Quality**: `maven-shade-plugin` (`3.6.2`), JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Internet / External Service Required**: Optional (`LLM_API_KEY` for remote OpenAI-compatible endpoints); defaults safely to offline `MOCK` mode without credentials.

---

## 6. Folder Structure
```text
03-AI-Chatbot-Tool/
├── .env.example
├── config/checkstyle.xml
├── docs/ARCHITECTURE.md
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/java/dev/javaprojects/aichatbot/
    │   ├── ChatBackend.java
    │   ├── ChatbotException.java
    │   ├── CommandProcessor.java
    │   ├── Config.java
    │   ├── Conversation.java
    │   ├── HttpTransport.java
    │   ├── Main.java
    │   ├── SecretRedactor.java
    │   ├── SseParser.java
    │   └── TokenBudget.java
    └── test/java/dev/javaprojects/aichatbot/
        └── ChatbotTest.java
```

---

## 7. Prerequisites
- **JDK 21+** (`java` and `javac`)
- Optional `LLM_API_KEY`, `LLM_BASE_URL`, `LLM_MODEL` environment variables (see `.env.example`) for live endpoints

---

## 8. Build and Run

### Windows (PowerShell / CMD)
```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp clean verify -Pquality
java -jar target\ai-chatbot-tool-1.0.0.jar --demo
java -jar target\ai-chatbot-tool-1.0.0.jar --mock
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/ai-chatbot-tool-1.0.0.jar --demo
java -jar target/ai-chatbot-tool-1.0.0.jar --mock
```

---

## 9. Testing Instructions
```bash
./mvnw -B -ntp clean verify -Pquality
```
JaCoCo line coverage across all non-`Main` classes is `315/434` (`72.6%`) and `315/409` (`77.0%`) excluding live network `JdkHttpTransport` calls (`TokenBudget` `94.7%`, `Conversation` `87.7%`, `CommandProcessor` `87.1%`, `SseParser` `81.6%`). Tests verify fragmented mid-JSON/mid-line SSE chunk reconstruction, context trimming keeping system + latest prompt intact, `429 (Retry-After: 3) -> 500 -> 200` retry cadence using `FakeHttpTransport`, missing-key selection of `MockChatBackend` with visible notice, request JSON shape, REPL slash commands, and strict absence of the API key across every captured log line.

---

## 10. Demo Evidence
Captured from real invocations of `target\ai-chatbot-tool-1.0.0.jar`:

```text
> java -jar target\ai-chatbot-tool-1.0.0.jar --demo
[Notice] LLM_API_KEY is unset; running in offline MOCK mode (model=gpt-4o-mini). Set LLM_API_KEY to enable live HTTP streaming.
Type a message or slash command (/new, /save, /load, /system, /model, /tokens, /retry, /exit).
[MOCK:gpt-4o-mini] Echoing response for prompt (2 message(s) in context): Hello Java 21
Context window estimate: 41 / 4096 tokens across 3 turn(s).
Saved transcript to ...\transcript.json
Started a new conversation.
Loaded 2 turn(s) from ...\transcript.json
Goodbye.
Demo Mode=MOCK TurnsAfterReload=2 TranscriptBytes=290

> java -jar target\ai-chatbot-tool-1.0.0.jar --badflag
Error: Unknown option: --badflag
(Exit code: 2)
```

---

## 11. Known Limitations & Notes
- Live TLS requests against a real paid LLM provider API (`JdkHttpTransport`) are **UNVERIFIED** here because no user API key was configured; all SSE, retry, header handling, request building, and redaction flows run through `FakeHttpTransport`.
- Context token counting uses the documented `ceil(chars / 4) + 4` approximation rather than model-specific BPE vocab tables.

---

## 12. Testing Status
- **Built**: Yes (`maven.compiler.release=21` compiled with `-Xlint:all -Werror`, zero warnings; Checkstyle + SpotBugs `-Pquality` passed with 0 findings).
- **Run**: Yes (`--demo` REPL session in offline MOCK mode verifying streaming, token counting, JSON transcript save/reload; `--badflag` exiting `2`).
- **Tested**: 4 / 4 JUnit 5 tests passed (0 failed, 0 skipped).
- **Unverified**: Live HTTPS calls via `JdkHttpTransport` against an external paid OpenAI-compatible API endpoint (requires user `LLM_API_KEY`).
