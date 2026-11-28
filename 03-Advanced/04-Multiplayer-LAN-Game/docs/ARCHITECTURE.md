# Architecture — 04-Multiplayer-LAN-Game ("Orb Rush")

## 1. Overview & Goals
**04-Multiplayer-LAN-Game ("Orb Rush")** is a Java 21 real-time 2–4 player LAN arena game combining reliable TCP (`ServerSocket` / `Socket`) lobby coordination with low-latency UDP (`DatagramChannel`) binary simulation snapshots. Deterministic integer/fixed-point-clean game rules run identically in server simulation, client prediction/reconciliation, and offline simulated network tests (`NetSim`).

---

## 2. Components

| Component | Package / Class | Responsibility |
| --- | --- | --- |
| **Deterministic World** | `GameWorld`, `PlayerState`, `OrbState` | Pure arena simulation (800×600, 30 Hz fixed tick, input bitmask `UP\|DOWN\|LEFT\|RIGHT`, orb collision scoring, 60 s countdown, deterministic seeded PRNG spawns, canonical state hash). Zero UI or socket dependencies. |
| **Versioned Binary Protocol** | `Protocol` | Big-endian `ByteBuffer` UDP packet codec (`MAGIC = 0x4F52`, `VERSION = 1`) for `INPUT` (`playerId`, `seq`, `bitmask`) and `SNAPSHOT` (`tick`, `remainingTicks`, `lastAckSeq[]`, player positions/velocities/scores, active orbs), rejecting truncated/bad packets safely. |
| **TCP Lobby + Game Server** | `GameServer` | Accepts 2–4 TCP lobby clients (virtual thread per connection, line-framed JSON control messages `JOIN`, `READY`, `START`, `MATCH_END`, `BYE`), starts UDP loop ticking world at 30 Hz and broadcasting UDP snapshots at 20 Hz. |
| **Client & Reconciliation** | `GameClient` | Joins TCP lobby, transmits sequenced UDP inputs (`ClientInput`), applies local prediction + server reconciliation (replaying unacknowledged inputs from authoritative state), and interpolates remote player entities smoothly across snapshot pairs. |
| **Fault-Injection Proxy** | `NetSim` | Programmable in-memory/loopback packet impairment simulator (configurable latency, jitter, packet drop %, reordering) verifying match stability & reconciliation under lossy networks. |
| **UI Layer** | `ArenaPanel`, `LobbyFrame`, `Main` | Thin Java2D (`JPanel` `paintComponent` + `RenderingHints` anti-aliasing) renderer & lobby controls plus `--server`, `--join`, and headless `--demo` modes. |

---

## 3. Binary UDP Protocol (`VERSION = 1`)
All multi-byte fields use big-endian network byte order (`ByteOrder.BIG_ENDIAN`):

- **Packet Header (4 bytes)**:
  - `short magic` = `0x4F52` (`'O' 'R'`)
  - `byte version` = `1`
  - `byte type` (`1 = CLIENT_INPUT`, `2 = SERVER_SNAPSHOT`)
- **`CLIENT_INPUT` (`14` bytes total)**:
  - Header (4) + `byte playerId` (1) + `int sequence` (4) + `byte inputMask` (`bit0=UP, bit1=DOWN, bit2=LEFT, bit3=RIGHT`) + `int clientTick` (4).
- **`SERVER_SNAPSHOT` (`4 + 1 + 4 + 2 + P * 25 + O * 10` bytes)**:
  - Header (4) + `byte playerCount` (`1..4`) + `int serverTick` (4) + `int remainingTicks` (4) + `byte matchState` (`0=LOBBY, 1=RUNNING, 2=FINISHED`).
  - Per player: `byte id`, `int lastAckSeq`, `float x`, `float y`, `int score`, `byte connected`.
  - `byte orbCount` + per orb: `int id`, `float x`, `float y`, `byte value`.

---

## 4. Threading Model
- `GameServer` spawns lightweight virtual threads per TCP lobby client for control messages and runs one dedicated fixed-step UDP/simulation thread driving 30 Hz simulation steps and 20 Hz snapshot broadcasts cleanly.
- `GameClient` uses a non-blocking UDP selector/read loop feeding thread-safe concurrent state snapshots to the Swing EDT (`javax.swing.Timer` at ~60 Hz repaint rate).
- Clean `AutoCloseable` shutdown closes UDP channels, server sockets, and executors gracefully within 1 second even on mid-match disconnect.

---

## 5. Error & Resilience Strategy
- Corrupted/truncated/fuzz UDP datagrams or unsupported protocol versions fail checksum/length/version checks cleanly without throwing uncaught exceptions on server/client receive loops.
- Mid-game client TCP/UDP disconnect marks the player disconnected, keeps remaining players running or finishes cleanly without server crash.
- Headless integration tests validate full 3-client match convergence with `100 ms` simulated latency + `5%` packet loss via `NetSim`.

---

## 6. Known Limitations
- **Rendering Output**: Headless CI/CLI tests verify simulation determinism, binary protocol fuzz resilience, reconciliation, and 3-client lossy convergence; real human visual inspection of live Java2D interpolation requires opening multiple windows on a desktop display (`UNVERIFIED` visually).
- TCP control channel relies on trusted LAN peers (no external matchmaking NAT hole punching or TLS encryption).
