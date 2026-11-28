# Architecture — 18-Coding-Test-Platform

> [!CAUTION]
> **Security Warning (`LocalProcessSandbox` vs OS Containers)**: Java removed `SecurityManager`, so `LocalProcessSandbox` executes compiled Java submissions inside a resource-bounded child JVM under the **current OS user's permissions** — it provides **time, heap (`-Xmx`), and output limits, NOT OS filesystem/network isolation**. Always run untrusted public submissions inside `--docker` (rootless/network-disabled Linux containers with seccomp & cgroups) and never execute untrusted code locally as a privileged user.

---

## 1. Overview & Goals
**18-Coding-Test-Platform** (`ctp` CLI) implements an offline competitive programming judge backed by SQLite (`sqlite-jdbc`), natural-order problem test discovery (`test2.in` before `test10.in`), a pluggable `Sandbox` (`LocalProcessSandbox` + `DockerSandbox` template), all 8 verdicts (`AC`, `WA`, `TLE`, `MLE`, `RE`, `CE`, `OLE`, `IE`), and ACM ICPC penalty scoreboards.

---

## 2. Verdict Decision Flow
```text
Submission Java Source
  ├─▶ 1. Compile with javac / JavaCompiler (CE on compile diagnostics)
  ├─▶ 2. Natural-sort testN.in / testN.out pairs (N numeric, e.g. 1..10)
  ├─▶ 3. Execute Sandbox per test with stdin + -Xmx<mb> + timeoutMs + maxOutputBytes
  │      ├─▶ Output > maxOutputBytes -> kill process tree -> OLE
  │      ├─▶ Timeout exceeded        -> kill process tree -> TLE
  │      ├─▶ OutOfMemoryError in err -> MLE
  │      ├─▶ Non-zero exit code      -> RE
  │      └─▶ Normalized stdout mismatch -> WA
  └─▶ 4. All tests match -> AC -> Persist SQLite submission & recompute ACM scoreboard
```

---

## 3. Core Components

| Class | Responsibility |
| --- | --- |
| `PlatformException` | Domain runtime exception covering storage, missing problem files, and CLI misuse. |
| `Verdict` | Enum defining `AC`, `WA`, `TLE`, `MLE`, `RE`, `CE`, `OLE`, `IE`. |
| `NaturalOrderComparator` | Compares numeric runs numerically (`test2.in` < `test10.in`). |
| `Sandbox` | Execution abstraction implemented by `LocalProcessSandbox` and `DockerSandbox` (`docker run --rm --network=none ...`, returning `IE` cleanly if Docker daemon is stopped). |
| `JudgeService` | Discovers problem suites, compiles submissions, runs all test cases stopping on first non-`AC` verdict, persists SQLite submissions, and calculates ACM penalty standings (`solved DESC, penalty ASC`). |
| `Database` | SQLite WAL + FK store tracking problems, contest start timestamps, and submissions (`PRAGMA user_version = 1`). |

---

## 4. Known Limitations
- `DockerSandbox` is implemented as a ready `--docker` CLI/container template (`docker run --rm --network=none ...`) and marks **`UNVERIFIED`** when Docker daemon is unavailable/stopped on the host.
- Peak RSS tracking in `LocalProcessSandbox` relies on JVM `-Xmx` heap limits plus `OutOfMemoryError` detection rather than Linux cgroups.
