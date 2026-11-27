# Architecture — 03-AI-Chatbot-Tool

## 1. Overview & Goals
**03-AI-Chatbot-Tool** is a Java 21 interactive CLI LLM assistant using `java.net.http.HttpClient` streaming Server-Sent Events (`SSE`), OpenAI-compatible Chat Completions JSON, context token budgeting, exponential backoff honoring `Retry-After`, secret-redacted logging, and a zero-key `MockBackend` fallback when `LLM_API_KEY` is unset.

---

## 2. Components

| Component | Package / Class | Responsibility |
| --- | --- | --- |
| **Config & Redaction** | `Config`, `SecretRedactor` | Reads `LLM_API_KEY` (stored securely, masked via `SecretRedactor.redact(...)`), `LLM_BASE_URL`, `LLM_MODEL`, timeouts, and token caps from `Map<String, String>` env abstraction. |
| **Chat Domain & Budgeting** | `Conversation`, `TokenBudget` | Manages immutable turn records (`system`, `user`, `assistant`), heuristic token counting (`ceil(chars/4) + 4`), oldest-turn pruning keeping `system` + latest user turn, and JSON save/load. |
| **SSE Frame Parser** | `SseParser` | Incremental streaming line/chunk state machine assembling `event:`/`data:` frames across arbitrary network chunk boundaries, handling `data: [DONE]` termination and delta text extraction. |
| **Backend & Retry** | `ChatBackend`, `HttpChatBackend`, `MockChatBackend`, `HttpTransport` | Injectable `HttpTransport` (`JdkHttpTransport` + deterministic `FakeHttpTransport`) supporting SSE streaming (`BodyHandlers.ofLines()`), retry backoff honoring numeric `Retry-After` on `429`/`5xx`, and `CompletableFuture` cancellation. |
| **REPL & Commands** | `CommandProcessor`, `Main` | Parses `/new`, `/save`, `/load`, `/system`, `/model`, `/tokens`, `/retry`, `/exit`, registers JVM shutdown hook for graceful in-flight cancellation on `Ctrl+C`, and drives interactive I/O. |

---

## 3. Data Flow
```text
  User Prompt ──▶ Conversation.addUserMessage() ──▶ TokenBudget.trimToFit(maxTokens)
                                                        │ (keeps system + latest user)
                                                        ▼
  ChatBackend.streamChat(messages, model, onToken) ◀── Config (HTTP if key set, else MOCK)
       │
       ├──▶ HttpTransport.sendStreaming() [retries 429/5xx w/ Retry-After]
       │         │
       │         ▼
       └──▶ SseParser.consumeStream() ──▶ incremental token stdout + full assistant reply
                                               │
                                               ▼
                                  Conversation.addAssistantMessage()
```

---

## 4. Token Estimation Heuristic
- Because offline JVM clients do not ship native BPE tokenizer tables for arbitrary third-party LLMs, `TokenBudget` estimates tokens per turn as:
  `tokens(msg) = max(1, (content.length() + 3) / 4) + 4` (4 overhead tokens per role header, ~4 chars/token English average).
- When total tokens exceed `maxContextTokens`, `TokenBudget.trim(...)` removes earliest intermediate (`user`/`assistant`) pairs while preserving index `0` (`system` prompt, if present) and the final active `user` message intact.

---

## 5. Concurrency & Cancellation Model
- In-flight HTTP requests execute via `CompletableFuture<ResponseResult>` with per-request connect and response timeouts configured explicitly on `java.net.http.HttpClient`.
- Pressing `Ctrl+C` triggers the registered JVM shutdown hook, canceling the active `CompletableFuture` cleanly (`future.cancel(true)`), closing any open line stream, and letting `CommandProcessor` terminate without lingering worker threads.

---

## 6. Security & Error Handling Notes
- **Never Log Secrets**: Every HTTP debug/retry log message passes through `SecretRedactor.redact(msg, apiKey)`, scrubbing exact API keys and `Bearer ...` headers (`Bearer ***REDACTED***`). Tests explicitly verify log sinks never receive key substrings even across HTTP failures.
- **Strict Failure Surfacing**: Invalid CLI options, unreadable save/load paths, non-retryable 4xx HTTP responses, and exhausted retry attempts raise `ChatbotException` with redacted messages and non-zero CLI exit codes cleanly.
- TLS certificate verification remains strictly enabled on `HttpClient.newBuilder()`.
