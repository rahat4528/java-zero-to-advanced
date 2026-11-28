# 04-Multiplayer-LAN-Game ("Orb Rush")

A Java 21 2–4 player real-time LAN arena game combining reliable TCP (`ServerSocket` + virtual threads) lobby management with 30 Hz fixed-step authoritative UDP (`DatagramChannel`) simulation, 20 Hz binary `ByteBuffer` snapshot broadcasts, client-side prediction & reconciliation, remote player interpolation, Java2D arena rendering, and a deterministic `NetSim` latency/jitter/packet-loss simulator.

---

## 1. Overview & Architecture
**04-Multiplayer-LAN-Game ("Orb Rush")** isolates deterministic 30 Hz arena rules (`GameWorld`) and big-endian binary serialization (`Protocol`) from TCP/UDP networking (`GameServer`, `GameClient`, `NetSim`) and thin Java2D rendering (`ArenaFrame`). See [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) for wire packet byte layouts, threading, prediction/reconciliation flow, and resilience details.

---

## 2. Problem Statement
Real-time multiplayer games quickly diverge or crash when UDP packets drop, arrive late, get corrupted/truncated on the wire, or tie rendering directly to unbuffered server positions without prediction or smoothing.

---

## 3. Objectives
- Support 2–4 player "Orb Rush" matches in an 800×600 arena collecting timed orbs across a 60-second clock.
- Coordinate lobby create/join, ready checks, match start, and graceful disconnect notices over TCP (`ServerSocket`).
- Execute server-authoritative 30 Hz fixed-step simulation and broadcast 20 Hz versioned big-endian binary snapshots over UDP (`DatagramChannel`).
- Apply immediate local client prediction + input-sequence reconciliation alongside remote player interpolation and simulated network impairment testing (`NetSim`).

---

## 4. Features
- **Deterministic Simulation (`GameWorld`)**: Fixed `1/30` s step, normalized diagonal movement, boundary clamping, orb scoring (`+1`/`+3`), and 64-bit FNV-1a replay state hash.
- **Versioned Binary Protocol (`Protocol`)**: Compact big-endian `ByteBuffer` codec (`MAGIC = 0x4F52`, `VERSION = 1`) guarding against truncated, out-of-range, NaN/Inf, or fuzzed packets.
- **Prediction & Reconciliation (`GameClient`)**: Queues unacknowledged `PendingInput` bitmasks, predicts locally, and replays pending steps over authoritative server snapshots cleanly.
- **Impairment Simulator (`NetSim`)**: Injects configurable base latency, jitter, and packet drop probability during integration tests and `--demo`.

---

## 5. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — virtual threads (`newVirtualThreadPerTaskExecutor()`), immutable records (`PlayerState`, `OrbState`, `ClientInputPacket`, `SnapshotPacket`, `PendingInput`), switch expressions.
- **Networking & UI**: Pure JDK (`java.net.ServerSocket`, `java.nio.channels.DatagramChannel`, `java.nio.ByteBuffer`, Swing + Java2D). Zero external runtime dependencies.
- **Packaging & Quality**: `maven-jar-plugin` (`Main-Class` manifest), JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Internet / External Service Required**: No (loopback/LAN only).

---

## 6. Folder Structure
```text
04-Multiplayer-LAN-Game/
├── config/checkstyle.xml
├── docs/ARCHITECTURE.md
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/java/dev/javaprojects/orbrush/
    │   ├── ArenaFrame.java
    │   ├── GameClient.java
    │   ├── GameServer.java
    │   ├── GameWorld.java
    │   ├── Main.java
    │   ├── NetSim.java
    │   ├── OrbRushException.java
    │   └── Protocol.java
    └── test/java/dev/javaprojects/orbrush/
        └── OrbRushTest.java
```

---

## 7. Prerequisites
- **JDK 21+** (`java` and `javac`)
- Desktop display for interactive Java2D play (`--demo` and all integration tests run headlessly)

---

## 8. Build and Run

### Windows (PowerShell / CMD)
```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp clean verify -Pquality
java -jar target\orb-rush-lan-game-1.0.0.jar --host --port 6500 --name Alice
java -jar target\orb-rush-lan-game-1.0.0.jar --join 127.0.0.1:6500 --name Bob
java -jar target\orb-rush-lan-game-1.0.0.jar --demo
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/orb-rush-lan-game-1.0.0.jar --host --port 6500 --name Alice
java -jar target/orb-rush-lan-game-1.0.0.jar --join 127.0.0.1:6500 --name Bob
java -jar target/orb-rush-lan-game-1.0.0.jar --demo
```

---

## 9. Testing Instructions
```bash
./mvnw -B -ntp clean verify -Pquality
```
JaCoCo line coverage across core simulation and netcode classes is `587/660` (`88.9%`), including `GameWorld` (`97.0%`), `Protocol` (`94.9%`), `NetSim` (`92.1%`), `GameServer` (`84.8%`), and `GameClient` (`83.0%`), and `587/750` (`78.3%`) across all non-`Main` classes including the interactive Java2D canvas. Tests verify 120-tick deterministic state hashes, 1,000-packet seeded binary protocol fuzzing, orb collision scoring, client prediction reconciliation, and a live 3-client loopback TCP/UDP match under `100 ms` latency + `5%` packet loss including abrupt mid-game client disconnect.

---

## 10. Demo Evidence
Captured from real invocations of `target\orb-rush-lan-game-1.0.0.jar`:

```text
> java -jar target\orb-rush-lan-game-1.0.0.jar --demo
OrbRush Demo Phase=FINISHED ServerTick=35 Players=3 P1SnapshotAck=12 Hash=d9afa0186c62eb5c

> java -jar target\orb-rush-lan-game-1.0.0.jar --badflag
Error: Unknown option: --badflag
(Exit code: 2)
```

---

## 11. Known Limitations & Honest Status Notes
- **Java2D Arena Visual Rendering**: Visual smoothness, anti-aliasing, and multi-window WASD control feel (`ArenaFrame`) are **UNVERIFIED** visually without interactive multi-window desktop gameplay; server simulation, binary UDP framing, reconciliation, interpolation math, and lossy 3-client convergence are directly tested.
- UDP gameplay packets are unencrypted (`MAGIC=0x4F52`, `VERSION=1`) and intended strictly for trusted LAN sessions.

---

## 12. Testing Status
- **Built**: Yes (`maven.compiler.release=21` compiled with `-Xlint:all -Werror`, zero warnings; Checkstyle + SpotBugs `-Pquality` passed with 0 findings).
- **Run**: Yes (`--demo` 3-client lossy `NetSim` match reaching `FINISHED`; `--badflag` exiting `2`).
- **Tested**: 5 / 5 JUnit 5 tests passed (0 failed, 0 skipped), including 1,000-iteration protocol fuzz test and `100 ms` / `5%` loss 3-client match.
- **Unverified**: Interactive human keyboard play inside live `ArenaFrame` Java2D windows.
