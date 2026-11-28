# 18-Coding-Test-Platform

> [!CAUTION]
> **Sandboxing Security Notice**: Java removed `SecurityManager`. `LocalProcessSandbox` enforces compile checks, `-Xmx` heap bounds, process-tree timeout kills, and stdout caps, **NOT filesystem or network isolation**. Submissions under `LocalProcessSandbox` run with your OS user privileges. Use `--docker` (with a running rootless/network-disabled Docker daemon) before executing untrusted third-party code.

A Java 21 competitive programming judge (`ctp` CLI) backed by SQLite (`sqlite-jdbc`), natural-alphanumeric test discovery (`test2.in` before `test10.in`), a pluggable `Sandbox` (`LocalProcessSandbox` + `DockerSandbox` template), all 8 canonical verdicts (`AC`, `WA`, `TLE`, `MLE`, `RE`, `CE`, `OLE`, `IE`), `6` bundled problems (`8–10` test cases each), `8` sample Java solutions, and ACM ICPC penalty scoreboard calculation.

---

## 1. Overview & Architecture
**18-Coding-Test-Platform** cleanly separates problem test loading (`NaturalOrderComparator`, `JudgeService`), sandbox execution (`Sandbox`), and SQLite persistence (`Database`) so both local JVM testing and Docker isolation share one judging pipeline. See [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) for the verdict state flow and Docker flags.

---

## 2. Problem Statement
Educational coding judges break when lexicographical sorting places `test10.in` ahead of `test2.in`, hang indefinitely on `while (true)` or stdout-flooding programs (`OLE`), misclassify heap exhaustion (`MLE`) as generic runtime errors, or omit ACM wrong-submission penalty accounting.

---

## 3. Objectives
- Compile and judge Java 21 submissions across all 8 verdicts (`AC`, `WA`, `TLE`, `MLE`, `RE`, `CE`, `OLE`, `IE`).
- Sort problem test pairs numerically (`test1.in..test10.in`) via `NaturalOrderComparator`.
- Terminate infinite loops (`TLE`) and stdout flooders (`OLE`) cleanly via `ProcessHandle.descendants()` process-tree teardown.
- Compute ACM ICPC standings sorted by `solved DESC`, then `totalPenaltyMinutes ASC` (`solveTime + 20 * wrongNonCeAttemptsBeforeAc`).
- Ship `6` problems (`>= 8` tests each) plus `8` sample solutions ready for immediate CLI verification.

---

## 4. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — `javax.tools.JavaCompiler`, `ProcessHandle`, bounded stream readers, records.
- **Database**: `org.xerial:sqlite-jdbc:3.54.1.0` (FK ON, WAL mode, `busy_timeout = 5000`, `PRAGMA user_version = 1`).
- **Container Option (`UNVERIFIED`)**: `DockerSandbox` (`docker run --rm --network=none --read-only --cpus=1 --pids-limit=64 ...`) is implemented as a ready template (`UNVERIFIED` here because the Docker daemon is stopped).
- **Packaging & Quality**: `maven-shade-plugin` (`3.6.2`), JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Internet Required**: No.

---

## 5. Folder Structure
```text
18-Coding-Test-Platform/
├── config/checkstyle.xml
├── docs/ARCHITECTURE.md
├── samples/
│   ├── problems/      (p1_sum_two..p6_gcd, 8-10 .in/.out tests each)
│   └── solutions/     (8 Java submissions covering AC/WA/TLE/MLE/RE/CE/OLE)
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/java/dev/javaprojects/codingplatform/
    │   ├── Database.java
    │   ├── JudgeService.java
    │   ├── Main.java
    │   ├── NaturalOrderComparator.java
    │   ├── PlatformException.java
    │   ├── Sandbox.java
    │   └── Verdict.java
    └── test/java/dev/javaprojects/codingplatform/
        └── CodingPlatformTest.java
```

---

## 6. Prerequisites
- **JDK 21+** (`javac` required for compiling judged submissions)
- Optional running Docker daemon for `--docker`

---

## 7. Build and Run

### Windows (PowerShell / CMD)
```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp clean verify -Pquality
java -jar target\coding-test-platform-1.0.0.jar --demo
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/coding-test-platform-1.0.0.jar --demo
```

---

## 8. How to Use
- Judge a Java solution against a bundled problem:
  - `java -jar target/coding-test-platform-1.0.0.jar submit --user alice --problem p1_sum_two --file samples/solutions/SumAc.java`
- Print ACM penalty scoreboard from SQLite:
  - `java -jar target/coding-test-platform-1.0.0.jar scoreboard --db ctp.db`
- Run the automated 8-verdict matrix demo (`AC/WA/TLE/MLE/RE/CE/OLE/IE`):
  - `java -jar target/coding-test-platform-1.0.0.jar --demo`

---

## 9. Sample Output (`--demo`)
```text
SECURITY NOTE: LocalProcessSandbox has NO OS container/SecurityManager isolation; use --docker for untrusted code.
Matrix=[AC WA TLE MLE RE CE OLE IE] P1Tests=10
```

---

## 10. Testing Instructions
```bash
./mvnw.cmd -B -ntp clean verify -Pquality
```
`CodingPlatformTest` executes `3/3` tests (`0` failures, `0` skipped), Checkstyle passes with `0` violations, and SpotBugs reports `0` bugs. JaCoCo line coverage across local judge & database classes (`JudgeService`, `LocalProcessSandbox`, `Database`, `NaturalOrderComparator`, `Verdict`, `PlatformException`) is `328/379` (`86.5%`), and `328/408` (`80.4%`) across all non-`Main` classes including unexecuted `DockerSandbox`. Covered cases verify natural filename ordering (`test2.in` before `test10.in`), all 6 problem test suites, full 8-verdict matrix (`AC`, `WA`, `TLE`, `MLE`, `RE`, `CE`, `OLE`, `IE`), and ACM ICPC penalty sorting.

---

## 11. Known Limitations & Engineering Decisions
- **Docker Container Execution**: `DockerSandbox` runtime remains **`UNVERIFIED`** because Docker daemon is stopped in the verification environment.
- **Memory Limit Mechanism**: `LocalProcessSandbox` enforces JVM `-Xmx` heap ceilings rather than Linux cgroups RSS accounting.
