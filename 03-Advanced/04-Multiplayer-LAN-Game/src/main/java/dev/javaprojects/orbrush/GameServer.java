package dev.javaprojects.orbrush;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.DatagramChannel;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Authoritative Orb Rush game server managing TCP lobby connections (virtual threads) and a
 * fixed-step 30 Hz simulation loop broadcasting 20 Hz binary UDP snapshots.
 */
public final class GameServer implements AutoCloseable {
  private static final class ClientConn {
    final int playerId;
    final String name;
    final Socket socket;
    final PrintWriter out;
    volatile boolean ready;
    volatile SocketAddress udpEndpoint;

    ClientConn(int playerId, String name, Socket socket, PrintWriter out) {
      this.playerId = playerId;
      this.name = name;
      this.socket = socket;
      this.out = out;
    }
  }

  private final ServerSocket tcpServer;
  private final DatagramChannel udpChannel;
  private final ExecutorService tcpExecutor = Executors.newVirtualThreadPerTaskExecutor();
  private final Map<Integer, ClientConn> lobbyClients = new ConcurrentHashMap<>();
  private final Map<Integer, Integer> latestInputMasks = new ConcurrentHashMap<>();
  private final Map<Integer, Integer> latestAckSeqs = new ConcurrentHashMap<>();
  private final AtomicInteger nextId = new AtomicInteger(1);

  private final GameWorld world;
  private final NetSim serverOutSim;
  private final int tickPeriodMs;
  private final Object lifecycleLock = new Object();

  private Thread acceptThread;
  private Thread simThread;
  private volatile boolean running = true;
  private volatile boolean matchStarted;

  /** Starts server on given TCP/UDP ports (`0` picks ephemeral ports cleanly). */
  public GameServer(int tcpPort, int udpPort, long seed, int matchTicks, NetSim serverOutSim) {
    this(tcpPort, udpPort, seed, matchTicks, 33, serverOutSim);
  }

  /** Package-private constructor allowing accelerated tick rate during integration tests. */
  GameServer(
      int tcpPort,
      int udpPort,
      long seed,
      int matchTicks,
      int tickPeriodMs,
      NetSim serverOutSim) {
    this.world = new GameWorld(seed, matchTicks);
    this.tickPeriodMs = Math.max(5, tickPeriodMs);
    this.serverOutSim = Objects.requireNonNull(serverOutSim, "serverOutSim");
    try {
      this.tcpServer = new ServerSocket(tcpPort);
      this.udpChannel = DatagramChannel.open();
      this.udpChannel.bind(new InetSocketAddress(udpPort));
      this.udpChannel.configureBlocking(false);
    } catch (IOException ex) {
      close();
      throw new OrbRushException("Failed starting Orb Rush server sockets: " + ex.getMessage(), ex);
    }

    this.acceptThread = new Thread(this::acceptTcpLoop, "orbrush-tcp-accept");
    this.acceptThread.setDaemon(true);
    this.acceptThread.start();
  }

  public int tcpPort() {
    return tcpServer.getLocalPort();
  }

  public int udpPort() {
    try {
      return ((InetSocketAddress) udpChannel.getLocalAddress()).getPort();
    } catch (IOException ex) {
      throw new OrbRushException("Failed reading local UDP port", ex);
    }
  }

  /** Transitions server from lobby to live simulation if at least one player joined. */
  public void startMatchNow() {
    synchronized (lifecycleLock) {
      if (matchStarted || !running) {
        return;
      }
      if (lobbyClients.isEmpty()) {
        throw new OrbRushException("Cannot start match with zero players");
      }
      matchStarted = true;
      world.startMatch();
      broadcastTcp("START:" + world.remainingTicks());
      simThread = new Thread(this::simulationLoop, "orbrush-sim-30hz");
      simThread.start();
    }
  }

  private void acceptTcpLoop() {
    while (running) {
      try {
        Socket clientSocket = tcpServer.accept();
        tcpExecutor.submit(() -> handleTcpClient(clientSocket));
      } catch (IOException ex) {
        if (running) {
          System.getLogger(GameServer.class.getName())
              .log(System.Logger.Level.WARNING, "TCP accept error: " + ex.getMessage());
        }
        break;
      }
    }
  }

  private void handleTcpClient(Socket socket) {
    ClientConn conn = null;
    try (socket;
        BufferedReader in =
            new BufferedReader(
                new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
        PrintWriter out =
            new PrintWriter(
                new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true)) {
      String line;
      while ((line = in.readLine()) != null && running) {
        String cmd = line.trim();
        if (cmd.startsWith("JOIN:")) {
          int pid = nextId.getAndIncrement();
          if (pid > Protocol.MAX_PLAYERS || matchStarted) {
            out.println("ERROR:Lobby full or match already running");
            return;
          }
          String name = cmd.substring("JOIN:".length()).trim();
          if (name.isEmpty()) {
            name = "Player" + pid;
          }
          conn = new ClientConn(pid, name, socket, out);
          lobbyClients.put(pid, conn);
          synchronized (world) {
            world.addPlayer(pid);
          }
          out.println("WELCOME:" + pid + ":" + udpPort());
          broadcastLobbyRoster();
        } else if ("READY".equals(cmd) && conn != null) {
          conn.ready = true;
          broadcastLobbyRoster();
        } else if ("START".equals(cmd) && conn != null) {
          startMatchNow();
        } else if ("BYE".equals(cmd)) {
          break;
        }
      }
    } catch (IOException ignored) {
      // Mid-match or abrupt disconnect handled cleanly in finally.
    } finally {
      if (conn != null) {
        synchronized (world) {
          world.disconnectPlayer(conn.playerId);
        }
        lobbyClients.remove(conn.playerId);
        broadcastTcp("DISCONNECT:" + conn.playerId + ":" + conn.name);
      }
    }
  }

  private void simulationLoop() {
    final ByteBuffer recvBuf = ByteBuffer.allocate(512);
    double snapshotAccumulator = 0.0;
    long nextStepAtNs = System.nanoTime();

    while (running && world.phase() == GameWorld.MatchPhase.RUNNING) {
      drainIncomingUdp(recvBuf);
      synchronized (world) {
        world.step(new HashMap<>(latestInputMasks), new HashMap<>(latestAckSeqs));
      }
      snapshotAccumulator += (20.0 / 30.0);
      if (snapshotAccumulator >= 1.0 || world.phase() == GameWorld.MatchPhase.FINISHED) {
        if (snapshotAccumulator >= 1.0) {
          snapshotAccumulator -= 1.0;
        }
        broadcastUdpSnapshot();
      }
      if (world.phase() == GameWorld.MatchPhase.FINISHED) {
        broadcastTcp("MATCH_END");
        break;
      }

      nextStepAtNs += tickPeriodMs * 1_000_000L;
      long sleepNs = nextStepAtNs - System.nanoTime();
      if (sleepNs > 0L) {
        try {
          Thread.sleep(sleepNs / 1_000_000L, (int) (sleepNs % 1_000_000L));
        } catch (InterruptedException ex) {
          Thread.currentThread().interrupt();
          break;
        }
      } else {
        nextStepAtNs = System.nanoTime();
      }
    }
  }

  private void drainIncomingUdp(ByteBuffer recvBuf) {
    while (running) {
      recvBuf.clear();
      try {
        SocketAddress sender = udpChannel.receive(recvBuf);
        if (sender == null) {
          break;
        }
        int len = recvBuf.position();
        byte[] copy = new byte[len];
        recvBuf.flip();
        recvBuf.get(copy);
        Object decoded = Protocol.decode(copy, len);
        if (decoded instanceof Protocol.ClientInputPacket input) {
          ClientConn client = lobbyClients.get(input.playerId());
          if (client != null) {
            client.udpEndpoint = sender;
            latestInputMasks.put(input.playerId(), input.inputMask());
            latestAckSeqs.merge(input.playerId(), input.sequence(), Math::max);
          }
        }
      } catch (OrbRushException ignored) {
        // Drop malformed/fuzzed datagrams safely without crashing server.
      } catch (IOException ignored) {
        break;
      }
    }
  }

  private void broadcastUdpSnapshot() {
    final Protocol.SnapshotPacket snap;
    synchronized (world) {
      snap = world.toSnapshot();
    }
    byte[] payload = Protocol.encodeSnapshot(snap);
    for (ClientConn conn : lobbyClients.values()) {
      SocketAddress target = conn.udpEndpoint;
      if (target != null) {
        serverOutSim.send(
            payload,
            bytes -> {
              try {
                if (running && udpChannel.isOpen()) {
                  udpChannel.send(ByteBuffer.wrap(bytes), target);
                }
              } catch (IOException ignored) {
                // Ignore closed/transient UDP errors cleanly.
              }
            });
      }
    }
  }

  private void broadcastLobbyRoster() {
    List<String> summary =
        lobbyClients.values().stream()
            .map(c -> c.playerId + "=" + c.name + (c.ready ? "[R]" : ""))
            .toList();
    broadcastTcp("LOBBY:" + String.join(",", summary));
  }

  private void broadcastTcp(String message) {
    for (ClientConn client : lobbyClients.values()) {
      synchronized (client.out) {
        client.out.println(message);
        client.out.flush();
      }
    }
  }

  /** Returns immutable copy of current authoritative world snapshot cleanly. */
  public Protocol.SnapshotPacket currentSnapshot() {
    synchronized (world) {
      return world.toSnapshot();
    }
  }

  @Override
  public void close() {
    running = false;
    try {
      if (tcpServer != null) {
        tcpServer.close();
      }
    } catch (IOException ignored) {
      // Ignore shutdown exception cleanly.
    }
    try {
      if (udpChannel != null) {
        udpChannel.close();
      }
    } catch (IOException ignored) {
      // Ignore shutdown exception cleanly.
    }
    if (simThread != null) {
      try {
        simThread.join(1000L);
      } catch (InterruptedException ex) {
        Thread.currentThread().interrupt();
      }
    }
    tcpExecutor.shutdownNow();
  }
}
