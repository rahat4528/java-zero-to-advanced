# Architecture — 19-Auto-Post-Scheduler

## 1. Overview & Goals
**19-Auto-Post-Scheduler** (`aps` CLI daemon) manages recurring and one-shot social/webhook post schedules persisted in SQLite (`sqlite-jdbc`) with atomic transaction claiming across competing worker connections, crashed-worker lease recovery, a Feb-29-aware 5-field cron-lite parser, configurable grace-window missed-run policies, `FileChannel` / `MockChannel` / `HmacSHA256`-signed `WebhookChannel` publishers, and graceful JVM shutdown hooks.

---

## 2. Atomic Claim & Recovery State Machine
```text
                ┌──────────────┐   lease expired (> staleAfter)
                │  PROCESSING  │───────────────────────────────┐
                └──────▲───────┘                               │
                       │ BEGIN IMMEDIATE claim (1 worker wins) ▼
┌─────────┐      ┌─────┴─────┐      publish success      ┌───────────┐
│ Created │─────▶│  PENDING  │──────────────────────────▶│ PUBLISHED │
└─────────┘      └─────▲─────┘                           └───────────┘
                       │ retry backoff (attempts < max)        │ (or reschedule next cron)
                       └──────────┐                            │
                                  │ exhausted retries          ▼
                             ┌────┴─────┐
                             │  FAILED  │
                             └──────────┘
```

---

## 3. Core Components

| Class | Responsibility |
| --- | --- |
| `SchedulerException` | Domain runtime exception covering cron syntax, missing secrets, storage errors, and CLI flags. |
| `CronSchedule` | 5-field cron-lite parser (`min hour dom month dow`) supporting ranges, steps, lists, and multi-year leap-year rollover (`Feb 29` -> `2028-02-29`). |
| `MissedPolicy` | Enum controlling late startup recovery: `RUN_ONCE_IMMEDIATELY` vs `SKIP_TO_NEXT` relative to grace window (`Clock`). |
| `PublishChannel` | Target delivery interface implemented by `FileChannel`, `MockChannel`, and `WebhookChannel` (HTTP POST + `X-Signature-256: sha256=<HmacSHA256>`). |
| `PostRepository` | SQLite WAL + FK store executing `BEGIN IMMEDIATE` atomic row claiming (`0` double-claims across concurrent connections) and stale `PROCESSING` lease recovery. |
| `SchedulerEngine` | Poll loop (`ScheduledExecutorService`), grace-window missed-schedule resolution, channel dispatch, exponential retry, and JVM `Runtime.addShutdownHook` clean stop. |

---

## 4. Security & Known Limitations
- Webhook HMAC signing keys are read exclusively from environment variables (`.env.example` documented) or caller test parameters — never hardcoded or logged.
- Single-node SQLite `BEGIN IMMEDIATE` claiming prevents double publishing across multiple local connections/threads; multi-host clustering requires PostgreSQL or external coordination.
