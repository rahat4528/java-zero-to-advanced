package dev.javaprojects.tictactoe;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Virtual-thread TCP transport peer supporting host accept / client connect, LAN IPv4 discovery,
 * synchronized line framing, and 5-second heartbeat keepalives.
 */
public final class NetPeer implements AutoCloseable {
  /** Heartbeat transmission cadence per specification. */
  public static final long HEARTBEAT_INTERVAL_SECONDS = 5L;

  /** Socket read timeout detecting dead peers when 3 heartbeats pass unanswered. */
  public static final int SOCKET_TIMEOUT_MS = 16_000;

  private final ServerSocket serverSocket;
  private final AtomicBoolean closed = new AtomicBoolean(false);
  private final Object writeLock = new Object();
  private final ScheduledExecutorService heartbeatExecutor =
      Executors.newSingleThreadScheduledExecutor(
          r -> {
            Thread t = new Thread(r, "ttt-heartbeat");
            t.setDaemon(true);
            return t;
          });

  private volatile Socket activeSocket;
  private volatile BufferedWriter writer;
  private Thread ioThread;

  private NetPeer(ServerSocket serverSocket) {
    this.serverSocket = serverSocket;
  }

  /** Creates a host peer bound to {@code port} (use {@code 0} for an ephemeral test port). */
  public static NetPeer hostOn(int port) throws IOException {
    return new NetPeer(new ServerSocket(port, 4));
  }

  /** Connects directly as a client to {@code host}:{@code port}. */
  public static NetPeer connectTo(String host, int port) throws IOException {
    Socket s = new Socket(host, port);
    s.setSoTimeout(SOCKET_TIMEOUT_MS);
    NetPeer peer = new NetPeer(null);
    peer.attachSocket(s);
    return peer;
  }

  /** Returns the bound local TCP port (host mode or connected client socket). */
  public int localPort() {
    if (serverSocket != null) {
      return serverSocket.getLocalPort();
    }
    return activeSocket != null ? activeSocket.getLocalPort() : -1;
  }

  /** Discovers local non-loopback IPv4 LAN addresses suitable for display when hosting. */
  public static List<String> discoverLanIps() {
    List<String> ips = new ArrayList<>();
    try {
      Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
      while (ifaces != null && ifaces.hasMoreElements()) {
        NetworkInterface iface = ifaces.nextElement();
        if (!iface.isUp() || iface.isLoopback()) {
          continue;
        }
        Enumeration<InetAddress> addrs = iface.getInetAddresses();
        while (addrs.hasMoreElements()) {
          InetAddress addr = addrs.nextElement();
          if (addr instanceof Inet4Address ipv4 && !ipv4.isLoopbackAddress()) {
            ips.add(ipv4.getHostAddress());
          }
        }
      }
    } catch (SocketException ignored) {
      // Fallback safely to loopback display
    }
    if (ips.isEmpty()) {
      ips.add("127.0.0.1");
    }
    return List.copyOf(ips);
  }

  /** Starts background reader + 5-second heartbeat loop; accepts first client when hosting. */
  public void start(
      Runnable onConnected,
      Consumer<Protocol.Packet> onPacket,
      Consumer<String> onDisconnect) {
    Objects.requireNonNull(onConnected, "onConnected must not be null");
    Objects.requireNonNull(onPacket, "onPacket must not be null");
    Objects.requireNonNull(onDisconnect, "onDisconnect must not be null");

    ioThread =
        Thread.ofVirtual()
            .name(serverSocket != null ? "ttt-host-io" : "ttt-client-io")
            .start(
                () -> {
                  String reason = "Connection closed";
                  try {
                    if (serverSocket != null) {
                      Socket accepted = serverSocket.accept();
                      accepted.setSoTimeout(SOCKET_TIMEOUT_MS);
                      attachSocket(accepted);
                    }
                    onConnected.run();
                    heartbeatExecutor.scheduleAtFixedRate(
                        this::sendHeartbeatQuietly,
                        HEARTBEAT_INTERVAL_SECONDS,
                        HEARTBEAT_INTERVAL_SECONDS,
                        TimeUnit.SECONDS);
                    readPacketsLoop(onPacket);
                  } catch (IOException ex) {
                    reason = ex.getMessage() == null ? "Socket disconnected" : ex.getMessage();
                  } finally {
                    boolean alreadyClosed = closed.get();
                    closeInternal();
                    if (!alreadyClosed) {
                      onDisconnect.accept(reason);
                    }
                  }
                });
  }

  /** Encodes and sends one {@link Protocol.Packet} cleanly over the active TCP stream. */
  public void send(Protocol.Packet packet) throws IOException {
    String encoded = Protocol.encode(packet);
    synchronized (writeLock) {
      BufferedWriter out = writer;
      if (out == null || closed.get()) {
        throw new TicTacToeException("Not connected to remote peer");
      }
      out.write(encoded);
      out.newLine();
      out.flush();
    }
  }

  @Override
  public void close() {
    if (closed.compareAndSet(false, true)) {
      closeInternal();
      if (ioThread != null && Thread.currentThread() != ioThread) {
        try {
          ioThread.join(1000L);
        } catch (InterruptedException ex) {
          Thread.currentThread().interrupt();
        }
      }
    }
  }

  private void attachSocket(Socket socket) throws IOException {
    this.activeSocket = socket;
    synchronized (writeLock) {
      this.writer =
          new BufferedWriter(
              new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));
    }
  }

  private void readPacketsLoop(Consumer<Protocol.Packet> onPacket) throws IOException {
    BufferedReader reader =
        new BufferedReader(
            new InputStreamReader(activeSocket.getInputStream(), StandardCharsets.UTF_8));
    String line;
    while (!closed.get() && (line = reader.readLine()) != null) {
      if (line.isBlank()) {
        continue;
      }
      Protocol.Packet packet;
      try {
        packet = Protocol.decode(line);
      } catch (TicTacToeException ex) {
        sendHeartbeatSafeError(ex.getMessage());
        continue;
      }
      if (packet instanceof Protocol.Ping) {
        continue;
      }
      if (packet instanceof Protocol.Bye bye) {
        throw new IOException(
            "Opponent disconnected: " + (bye.reason().isBlank() ? "BYE" : bye.reason()));
      }
      onPacket.accept(packet);
    }
  }

  private void sendHeartbeatQuietly() {
    if (closed.get() || activeSocket == null) {
      return;
    }
    try {
      send(new Protocol.Ping());
    } catch (IOException | TicTacToeException ex) {
      close();
    }
  }

  private void sendHeartbeatSafeError(String message) {
    try {
      send(new Protocol.ErrorMsg(message));
    } catch (IOException | TicTacToeException ignored) {
      close();
    }
  }

  private void closeInternal() {
    closed.set(true);
    heartbeatExecutor.shutdownNow();
    Socket sock = activeSocket;
    if (sock != null) {
      try {
        sock.close();
      } catch (IOException ignored) {
        // Closing cleanly
      }
    }
    if (serverSocket != null) {
      try {
        serverSocket.close();
      } catch (IOException ignored) {
        // Closing cleanly
      }
    }
  }
}
