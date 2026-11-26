# 11-LAN-Tic-Tac-Toe

A Java 21 TCP networked Tic-Tac-Toe application featuring an authoritative host server (`--host --port`), LAN IPv4 address discovery, client join (`--join ip:port`), a 5-second keepalive heartbeat with disconnect detection, rematch starter alternation, and a 3×3 Swing board with winning-line highlighting.

---

## 1. Overview
**11-LAN-Tic-Tac-Toe** implements a server-authoritative 3×3 game over JDK `ServerSocket`/`Socket` virtual threads (`NetPeer`, `GameController`, `Protocol`) paired with a pure board engine (`GameBoard`) and a responsive Swing UI (`TicTacToeFrame`).

---

## 2. Problem Statement
Peer-to-peer board games frequently allow out-of-turn races when clients validate moves locally, hang indefinitely when an opponent drops without sending a clean `FIN`, or fail to alternate the starting player fairly across rematches.

---

## 3. Objectives
- Enforce server-authoritative move validation (turn order, empty cell, index `0..8`, round status) inside `GameBoard` on the host.
- Implement the full line protocol (`HELLO`, `START`, `MOVE`, `UPDATE`, `RESULT`, `REMATCH`, `PING` 5 s heartbeat, `BYE`, `ERROR`) in `Protocol`.
- Detect abrupt disconnects cleanly via EOF, socket read timeout (`16 s`), and explicit `BYE` notifications.
- Highlight the 3-cell winning line cleanly on the Swing 3×3 grid and swap the starting symbol (`X <-> O`) on `REMATCH`.

---

## 4. Features
- **LAN IPv4 Discovery & Host/Join Modes**: Lists non-loopback local IPv4 addresses on startup (`--host --port 5555`) and supports direct `--join ip:port` connections.
- **Complete Win/Draw & Error Validation (`GameBoard`)**: Evaluates all 8 win lines, detects draws, and rejects out-of-turn, occupied, out-of-range, and post-game moves.
- **5-Second Heartbeat & Disconnect Handling (`NetPeer`)**: Periodic `PING` packets keep idle connections healthy and surface clear disconnect notices when an opponent leaves.
- **Swing 3×3 UI (`TicTacToeFrame`)**: Disables non-turn cells cleanly, highlights winning lines in green, and provides `Rematch` and `Disconnect` actions.

---

## 5. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — virtual threads (`Thread.ofVirtual()`), `sealed interface Packet`, records, switch pattern matching.
- **Networking & UI**: Pure JDK (`java.net.ServerSocket`, `Socket`, `NetworkInterface`, `javax.swing.*`). Zero third-party runtime dependencies.
- **Packaging & Quality**: Standard executable `maven-jar-plugin` (`3.5.1`) manifest, JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Internet / External Service Required**: No (local loopback or LAN TCP socket).

---

## 6. Folder Structure
```text
11-LAN-Tic-Tac-Toe/
├── config/checkstyle.xml
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/java/dev/javaprojects/tictactoe/
    │   ├── GameBoard.java
    │   ├── GameController.java
    │   ├── Main.java
    │   ├── NetPeer.java
    │   ├── Protocol.java
    │   ├── TicTacToeException.java
    │   └── TicTacToeFrame.java
    └── test/java/dev/javaprojects/tictactoe/
        └── TicTacToeTest.java
```

---

## 7. Prerequisites
- **JDK 21+** (`java` and `javac`)
- Desktop display (`GraphicsEnvironment.isHeadless() == false`) to open the Swing board (`--demo` works headlessly)

---

## 8. Build and Run

### Windows (PowerShell / CMD)
```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp clean verify -Pquality
java -jar target\lan-tic-tac-toe-1.0.0.jar --host --port 5555 --name Alice
java -jar target\lan-tic-tac-toe-1.0.0.jar --join 127.0.0.1:5555 --name Bob
java -jar target\lan-tic-tac-toe-1.0.0.jar --demo
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/lan-tic-tac-toe-1.0.0.jar --host --port 5555 --name Alice
java -jar target/lan-tic-tac-toe-1.0.0.jar --join 127.0.0.1:5555 --name Bob
java -jar target/lan-tic-tac-toe-1.0.0.jar --demo
```

---

## 9. Testing Instructions
```bash
./mvnw -B -ntp clean verify -Pquality
```
JaCoCo line coverage across all non-`Main` classes is `383/472` lines (`81.1%`). Tests cover all 8 win lines for both `X` and `O`, draw state, invalid moves, round-trip protocol codec encoding/decoding, an end-to-end localhost TCP game + rematch starter swap + abrupt disconnect detection, and an EDT `TicTacToeFrame` smoke test.

---

## 10. Demo Evidence
Captured from real invocations of `target\lan-tic-tac-toe-1.0.0.jar`:

```text
> java -jar target\lan-tic-tac-toe-1.0.0.jar --demo
Discovered LAN IPv4 addresses: 192.168.1.104
Demo Board: X..OXO..X -> GameResult[winner=X, draw=false, line=[0, 4, 8]]
Encoded RESULT packet: RESULT|win|X|0,4,8

> java -jar target\lan-tic-tac-toe-1.0.0.jar --help
Usage:
  tictactoe --host [--port 5555] [--name Alice]
  tictactoe --join <ip:port> [--name Bob]
  tictactoe --demo

> java -jar target\lan-tic-tac-toe-1.0.0.jar --join badhostport
Network startup failed: Expected <ip>:<port>, got: badhostport
(Exit code: 1)
```

---

## 11. Known Limitations
- Multi-player matches require direct TCP reachability to the host port (`--port`, default `5555`) through any OS or router firewall.
- Communication uses plain TCP without authentication or TLS encryption; intended for trusted local networks.

---

## 12. Testing Status
- **Built**: Yes (`maven.compiler.release=21` compiled with `JBR-25.0.2`, `-Xlint:all -Werror`, zero warnings; Checkstyle + SpotBugs `-Pquality` passed with 0 findings).
- **Run**: Yes (`--demo` LAN IP discovery + board/protocol evaluation, `--help`, `--join` error validation, localhost TCP integration test, and EDT `TicTacToeFrame` smoke test).
- **Tested**: 4 / 4 JUnit 5 tests passed (0 failed, 0 skipped).
- **Unverified**: Two-machine multi-host LAN socket connection across separate physical devices and manual button clicking across two live GUI windows.
