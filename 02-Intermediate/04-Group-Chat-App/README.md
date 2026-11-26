# 04-Group-Chat-App

A Java 21 virtual-thread multi-client TCP chat server and threaded console client communicating via length-prefixed UTF-8 JSON frames over sockets (`localhost` or `--lan`).

---

## 1. Overview
**04-Group-Chat-App** implements a length-prefixed JSON wire protocol (`{type, from, to, text, ts}`) across `FrameCodec`, `Protocol`, `ChatServer`, `ClientHandler`, `ChatClient`, and `Main`. Each client is served on virtual threads with a bounded outgoing queue so slow consumers cannot stall the server or other participants.

---

## 2. Problem Statement
Line-based telnet chat servers often corrupt user console prompts on concurrent reads, break when messages contain newlines, or exhaust memory when slow readers fail to drain broadcast buffers.

---

## 3. Objectives
- Frame every message with a 4-byte big-endian length prefix (`<= 4096` bytes) read reliably via `DataInputStream.readFully`.
- Handle up to 50 concurrent clients on Java 21 virtual threads (`Executors.newThreadPerTaskExecutor`).
- Enforce case-insensitive unique nicknames (`1..24` non-whitespace chars), private whispers (`/w`), `/list`, `/nick`, `/quit`, join/leave announcements, and audit logging (`server.log`).
- Disconnect slow clients immediately upon bounded outgoing queue overflow without affecting healthy clients.

---

## 4. Features
- **Length-Prefixed Binary Framing (`FrameCodec`)**: Protects against TCP fragmentation, coalesced reads, invalid frame sizes, and malformed JSON.
- **Commands & Routing**: Public broadcasts, `/w <nick> <text>` whispers, `/list` online users, `/nick <newNick>` rename, and `/quit` clean exit.
- **Separated Client Reader Thread (`ChatClient`)**: Reads server frames asynchronously so incoming traffic prints cleanly alongside console input.
- **Audit Trail (`server.log`)**: Synchronized UTC timestamp logging of server start/stop, joins, messages, whispers, nick changes, slow-client drops, and disconnects.

---

## 5. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — virtual threads (`Thread.ofVirtual()`), records (`ChatMessage`), switch expressions, text blocks.
- **Networking**: JDK `java.net.ServerSocket` & `java.net.Socket` + `DataInputStream`/`DataOutputStream`.
- **JSON Serialization**: Jackson (`com.fasterxml.jackson.databind:jackson-databind:2.23.0`) — required by spec for wire payload encoding/decoding.
- **Packaging & Quality**: `maven-shade-plugin` (`3.6.2`), JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Internet / External Service Required**: No (runs over loopback `127.0.0.1` or LAN interfaces with `--lan`).

---

## 6. Folder Structure
```text
04-Group-Chat-App/
├── config/checkstyle.xml
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/java/dev/javaprojects/groupchat/
    │   ├── ChatClient.java
    │   ├── ChatException.java
    │   ├── ChatServer.java
    │   ├── ClientHandler.java
    │   ├── FrameCodec.java
    │   ├── Main.java
    │   └── Protocol.java
    └── test/java/dev/javaprojects/groupchat/
        └── GroupChatTest.java
```

---

## 7. Prerequisites
- **JDK 21+** (`java` and `javac`)
- Loopback networking (`127.0.0.1`); open firewall TCP port (default `5555`) if passing `--lan` across hosts

---

## 8. Build and Run

### Windows (PowerShell / CMD)
```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp clean verify -Pquality
java -jar target\group-chat-app-1.0.0.jar --server --port 5555 --log server.log
java -jar target\group-chat-app-1.0.0.jar --client --host 127.0.0.1 --port 5555 --nick Alice
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/group-chat-app-1.0.0.jar --server --port 5555 --log server.log
java -jar target/group-chat-app-1.0.0.jar --client --host 127.0.0.1 --port 5555 --nick Alice
```

---

## 9. Testing Instructions
```bash
./mvnw -B -ntp clean verify -Pquality
```
JaCoCo line coverage across non-`Main` classes is `286/422` lines (`67.8%`), including `FrameCodec` (`94.1%`), `ChatClient` (`74.7%`), and `Protocol` (`71.0%` combined). Tests cover 1-byte/coalesced framing, oversized frame rejection, 3-client localhost broadcast/private/list/malformed-JSON/disconnect integration, case-insensitive nickname conflicts, and bounded outgoing queue slow-client drops.

---

## 10. Demo Evidence
Captured from real invocations of `target\group-chat-app-1.0.0.jar`:

```text
> java -jar target\group-chat-app-1.0.0.jar --help
Usage:
  group-chat --server [--port 5555] [--log server.log] [--lan]
  group-chat --client [--host 127.0.0.1] [--port 5555] --nick <name>

> java -jar target\group-chat-app-1.0.0.jar --bogus
Unknown flag: --bogus
(Exit code: 1)

[LIVE SERVER + TWO CLIENTS ON PORT 15555]
Server stdout:
Chat server listening on port 15555

Alice stdout:
[HELLO] server: Welcome to group chat, Alice!
Connected as Alice. Commands: /w, /list, /nick, /quit

Bob stdout:
[HELLO] server: Welcome to group chat, Bob!
Connected as Bob. Commands: /w, /list, /nick, /quit

Recorded server.log:
2026-11-25T19:01:38.033953500Z SERVER START on port 15555
2026-11-25T19:01:39.322828800Z JOIN Alice from /127.0.0.1:10779
2026-11-25T19:01:39.405617500Z MSG [Alice]: Hello everyone!
2026-11-25T19:01:39.407625800Z NICK Alice -> Alice2
2026-11-25T19:01:39.409632500Z LEAVE Alice2
2026-11-25T19:01:39.627188700Z JOIN Bob from /127.0.0.1:10780
2026-11-25T19:01:39.684259Z LEAVE Bob
```

---

## 11. Known Limitations
- Wire traffic uses plain TCP without TLS encryption and no user passwords; deploy only on trusted private networks.
- In non-interactive piped stdin demos, sending `/quit` exits the client immediately before asynchronous server responses finish printing unless input stays open.

---

## 12. Testing Status
- **Built**: Yes (`maven.compiler.release=21` compiled with `JBR-25.0.2`, `-Xlint:all -Werror`, zero warnings; Checkstyle + SpotBugs `-Pquality` passed with 0 findings).
- **Run**: Yes (localhost server + two client JAR processes exchanging frames, `/nick`, `/quit`, and writing `server.log`, plus `--help` and `--bogus` CLI error exit).
- **Tested**: 3 / 3 JUnit 5 tests passed (0 failed, 0 skipped).
- **Unverified**: Multi-host physical LAN (`--lan`) firewall/subnet connectivity (verified on `127.0.0.1` loopback only).
