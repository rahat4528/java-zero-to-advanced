package dev.javaprojects.orbrush;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.channels.DatagramChannel;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Objects;

/**
 * Multiplayer Orb Rush client connecting over TCP for lobby control and UDP for sequenced inputs,
 * client-side prediction + server reconciliation, and remote player interpolation.
 */
public final class GameClient implements AutoCloseable {
  /** Buffered unacknowledged client input kept until server acknowledges its sequence number. */
  public record PendingInput(int seq, int mask) {}

  private final Socket tcpSocket;
  private final PrintWriter tcpOut;
  private final BufferedReader tcpIn;
  private final DatagramChannel udpChannel;
  private final InetSocketAddress serverUdpAddr;
  private final NetSim clientOutSim;

  private final int localPlayerId;
  private final Deque<PendingInput> pendingInputs = new ArrayDeque<>();
  private final Object stateLock = new Object();

  private int nextSeq = 1;
  private GameWorld.PlayerState predictedLocal;
  private Protocol.SnapshotPacket prevSnapshot;
  private Protocol.SnapshotPacket latestSnapshot;
  private long lastSnapshotNs;
  private volatile boolean running = true;
  private volatile boolean matchStarted;
  private volatile boolean matchEnded;
  private volatile String lobbyRoster = "";

  private Thread tcpReaderThread;
  private Thread udpReaderThread;

  /** Connects to a running {@link GameServer} TCP lobby, registers, and binds UDP channel. */
  public GameClient(String host, int tcpPort, String playerName, NetSim clientOutSim) {
    Objects.requireNonNull(host, "host");
    Objects.requireNonNull(playerName, "playerName");
    this.clientOutSim = Objects.requireNonNull(clientOutSim, "clientOutSim");
    try {
      this.tcpSocket = new Socket(host, tcpPort);
      this.tcpOut =
          new PrintWriter(
              new OutputStreamWriter(tcpSocket.getOutputStream(), StandardCharsets.UTF_8), true);
      this.tcpIn =
          new BufferedReader(
              new InputStreamReader(tcpSocket.getInputStream(), StandardCharsets.UTF_8));
      this.tcpOut.println("JOIN:" + playerName);
      String welcome = tcpIn.readLine();
      if (welcome == null || !welcome.startsWith("WELCOME:")) {
        throw new OrbRushException("Server rejected join: " + welcome);
      }
      String[] parts = welcome.split(":");
      this.localPlayerId = Integer.parseInt(parts[1]);
      int udpPort = Integer.parseInt(parts[2]);

      float spawnX = (localPlayerId % 2 == 1) ? 140.0f : GameWorld.ARENA_WIDTH - 140.0f;
      float spawnY = (localPlayerId <= 2) ? 140.0f : GameWorld.ARENA_HEIGHT - 140.0f;
      this.predictedLocal =
          new GameWorld.PlayerState(localPlayerId, 0, spawnX, spawnY, 0, true);

      this.serverUdpAddr = new InetSocketAddress(host, udpPort);
      this.udpChannel = DatagramChannel.open();
      this.udpChannel.connect(serverUdpAddr);
      this.udpChannel.configureBlocking(false);
    } catch (IOException ex) {
      throw new OrbRushException("Failed connecting client to server: " + ex.getMessage(), ex);
    }

    this.tcpReaderThread = new Thread(this::tcpReadLoop, "orbrush-tcp-client-" + localPlayerId);
    this.tcpReaderThread.setDaemon(true);
    this.tcpReaderThread.start();

    this.udpReaderThread = new Thread(this::udpReadLoop, "orbrush-udp-client-" + localPlayerId);
    this.udpReaderThread.setDaemon(true);
    this.udpReaderThread.start();
  }

  /** Marks local player ready in TCP lobby. */
  public void sendReady() {
    synchronized (tcpOut) {
      tcpOut.println("READY");
      tcpOut.flush();
    }
  }

  /** Requests host match start via TCP lobby. */
  public void sendStartMatch() {
    synchronized (tcpOut) {
      tcpOut.println("START");
      tcpOut.flush();
    }
  }

  /** Predicts local movement immediately and transmits sequenced UDP input to server. */
  public void sendInput(int inputMask) {
    int seq;
    synchronized (stateLock) {
      seq = nextSeq++;
      pendingInputs.addLast(new PendingInput(seq, inputMask));
      predictedLocal = GameWorld.advancePlayer(predictedLocal, inputMask, seq);
    }
    byte[] bytes =
        Protocol.encodeInput(
            new Protocol.ClientInputPacket(localPlayerId, seq, inputMask, seq));
    clientOutSim.send(
        bytes,
        payload -> {
          try {
            if (running && udpChannel.isOpen()) {
              udpChannel.write(ByteBuffer.wrap(payload));
            }
          } catch (IOException ignored) {
            // Transient UDP send failure handled cleanly via subsequent inputs.
          }
        });
  }

  /**
   * Reconciles authoritative server snapshot by resetting local position to authoritative state and
   * replaying all unacknowledged {@link PendingInput} steps cleanly.
   */
  public void applyAuthoritativeSnapshot(Protocol.SnapshotPacket snap) {
    Objects.requireNonNull(snap, "snap");
    synchronized (stateLock) {
      if (latestSnapshot == null || snap.serverTick() >= latestSnapshot.serverTick()) {
        prevSnapshot = latestSnapshot;
        latestSnapshot = snap;
        lastSnapshotNs = System.nanoTime();
        if (snap.phase() == GameWorld.MatchPhase.RUNNING) {
          matchStarted = true;
        } else if (snap.phase() == GameWorld.MatchPhase.FINISHED) {
          matchEnded = true;
        }
        for (GameWorld.PlayerState p : snap.players()) {
          if (p.id() == localPlayerId) {
            while (!pendingInputs.isEmpty() && pendingInputs.peekFirst().seq() <= p.lastAckSeq()) {
              pendingInputs.removeFirst();
            }
            GameWorld.PlayerState reconciled = p;
            for (PendingInput pending : pendingInputs) {
              reconciled =
                  GameWorld.advancePlayer(reconciled, pending.mask(), pending.seq());
            }
            predictedLocal = reconciled;
            break;
          }
        }
      }
    }
  }

  /** Returns reconciled local prediction + linearly interpolated remote player states. */
  public List<GameWorld.PlayerState> interpolatedPlayers() {
    synchronized (stateLock) {
      if (latestSnapshot == null) {
        return List.of(predictedLocal);
      }
      double elapsedMs = (System.nanoTime() - lastSnapshotNs) / 1_000_000.0;
      float alpha = (float) Math.max(0.0, Math.min(1.0, elapsedMs / 50.0));
      final List<GameWorld.PlayerState> out = new ArrayList<>();
      for (GameWorld.PlayerState curr : latestSnapshot.players()) {
        if (curr.id() == localPlayerId) {
          out.add(predictedLocal);
          continue;
        }
        GameWorld.PlayerState prev = findPlayer(prevSnapshot, curr.id());
        if (prev == null) {
          out.add(curr);
        } else {
          float ix = prev.x() + (curr.x() - prev.x()) * alpha;
          float iy = prev.y() + (curr.y() - prev.y()) * alpha;
          out.add(
              new GameWorld.PlayerState(
                  curr.id(), curr.lastAckSeq(), ix, iy, curr.score(), curr.connected()));
        }
      }
      return List.copyOf(out);
    }
  }

  private static GameWorld.PlayerState findPlayer(Protocol.SnapshotPacket snap, int playerId) {
    if (snap == null) {
      return null;
    }
    for (GameWorld.PlayerState p : snap.players()) {
      if (p.id() == playerId) {
        return p;
      }
    }
    return null;
  }

  private void tcpReadLoop() {
    try {
      String line;
      while (running && (line = tcpIn.readLine()) != null) {
        if (line.startsWith("LOBBY:")) {
          lobbyRoster = line.substring("LOBBY:".length());
        } else if (line.startsWith("START:")) {
          matchStarted = true;
        } else if ("MATCH_END".equals(line)) {
          matchEnded = true;
        }
      }
    } catch (IOException ignored) {
      // Closed socket exits thread cleanly.
    }
  }

  private void udpReadLoop() {
    ByteBuffer buf = ByteBuffer.allocate(2048);
    while (running) {
      try {
        buf.clear();
        int read = udpChannel.read(buf);
        if (read <= 0) {
          Thread.sleep(5L);
          continue;
        }
        byte[] packet = new byte[read];
        buf.flip();
        buf.get(packet);
        Object decoded = Protocol.decode(packet, read);
        if (decoded instanceof Protocol.SnapshotPacket snap) {
          applyAuthoritativeSnapshot(snap);
        }
      } catch (OrbRushException ignored) {
        // Ignore malformed packets cleanly.
      } catch (InterruptedException ex) {
        Thread.currentThread().interrupt();
        break;
      } catch (IOException ex) {
        if (running) {
          break;
        }
      }
    }
  }

  /** Helper constructor used strictly in reconciliation unit tests without sockets. */
  GameClient(int localPlayerId, GameWorld.PlayerState initialLocal) {
    this.tcpSocket = null;
    this.tcpOut = null;
    this.tcpIn = null;
    this.udpChannel = null;
    this.serverUdpAddr = null;
    this.clientOutSim = NetSim.passThrough();
    this.localPlayerId = localPlayerId;
    this.predictedLocal = initialLocal;
  }

  /** Simulates queueing a local predicted input purely offline for reconciliation testing. */
  void predictOfflineForTest(int inputMask) {
    synchronized (stateLock) {
      int seq = nextSeq++;
      pendingInputs.addLast(new PendingInput(seq, inputMask));
      predictedLocal = GameWorld.advancePlayer(predictedLocal, inputMask, seq);
    }
  }

  public int localPlayerId() {
    return localPlayerId;
  }

  public boolean isMatchStarted() {
    return matchStarted;
  }

  public boolean isMatchEnded() {
    return matchEnded;
  }

  public String lobbyRoster() {
    return lobbyRoster;
  }

  public GameWorld.PlayerState predictedLocal() {
    synchronized (stateLock) {
      return predictedLocal;
    }
  }

  public Protocol.SnapshotPacket latestSnapshot() {
    synchronized (stateLock) {
      return latestSnapshot;
    }
  }

  @Override
  public void close() {
    running = false;
    if (tcpOut != null) {
      try {
        tcpOut.println("BYE");
      } catch (Exception ignored) {
        // Ignore if socket already closed.
      }
    }
    try {
      if (tcpSocket != null) {
        tcpSocket.close();
      }
    } catch (IOException ignored) {
      // Ignore shutdown close error cleanly.
    }
    try {
      if (udpChannel != null) {
        udpChannel.close();
      }
    } catch (IOException ignored) {
      // Ignore shutdown close error cleanly.
    }
  }
}
