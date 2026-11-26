package dev.javaprojects.groupchat;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Multi-client TCP chat server supporting up to {@value #MAX_CLIENTS} concurrent virtual-thread
 * clients, case-insensitive nickname uniqueness, private routing, bounded per-client queues, and
 * {@code server.log} audit output.
 */
public final class ChatServer implements AutoCloseable {
  /** Maximum concurrent authenticated clients allowed. */
  public static final int MAX_CLIENTS = 50;

  /** Default per-client bounded outgoing queue capacity. */
  public static final int DEFAULT_QUEUE_CAPACITY = 64;

  private final ServerSocket serverSocket;
  private final Path logPath;
  private final int outgoingCapacity;
  private final ConcurrentHashMap<String, ClientHandler> clientsByKey = new ConcurrentHashMap<>();
  private final Set<ClientHandler> activeHandlers = ConcurrentHashMap.newKeySet();
  private final ExecutorService clientExecutor =
      Executors.newThreadPerTaskExecutor(Thread.ofVirtual().name("chat-client-", 0).factory());
  private final AtomicBoolean running = new AtomicBoolean(false);
  private final AtomicLong clientCounter = new AtomicLong(0L);
  private final Object logLock = new Object();

  private Thread acceptThread;

  /** Starts a chat server bound to {@code port} (use {@code 0} for an ephemeral port). */
  public ChatServer(int port, Path logPath) throws IOException {
    this(port, logPath, DEFAULT_QUEUE_CAPACITY);
  }

  /** Starts a chat server with configurable bounded per-client queue capacity. */
  public ChatServer(int port, Path logPath, int outgoingCapacity) throws IOException {
    this.logPath = Objects.requireNonNull(logPath, "logPath must not be null");
    if (outgoingCapacity <= 0) {
      throw new ChatException("outgoingCapacity must be positive");
    }
    this.outgoingCapacity = outgoingCapacity;
    Path parent = logPath.toAbsolutePath().normalize().getParent();
    if (parent != null) {
      Files.createDirectories(parent);
    }
    this.serverSocket = new ServerSocket(port, 50, InetAddress.getLoopbackAddress());
  }

  private ChatServer(ServerSocket serverSocket, Path logPath, int outgoingCapacity) {
    this.serverSocket = serverSocket;
    this.logPath = logPath;
    this.outgoingCapacity = outgoingCapacity;
  }

  /** Binds to any local interface (`0.0.0.0`) when LAN access is explicitly desired. */
  public static ChatServer bindAllInterfaces(int port, Path logPath) throws IOException {
    return new ChatServer(new ServerSocket(port, 50), logPath, DEFAULT_QUEUE_CAPACITY);
  }

  /** Starts accepting connections on a background virtual thread. */
  public void start() {
    if (!running.compareAndSet(false, true)) {
      return;
    }
    logEvent("SERVER START on port " + localPort());
    acceptThread = Thread.ofVirtual().name("chat-accept").start(this::acceptLoop);
  }

  /** Returns the actual bound TCP port. */
  public int localPort() {
    return serverSocket.getLocalPort();
  }

  /** Returns the count of currently authenticated nicknames. */
  public int onlineCount() {
    return clientsByKey.size();
  }

  private void acceptLoop() {
    while (running.get()) {
      try {
        Socket clientSocket = serverSocket.accept();
        if (activeHandlers.size() >= MAX_CLIENTS) {
          rejectFullServer(clientSocket);
          continue;
        }
        long id = clientCounter.incrementAndGet();
        ClientHandler handler = new ClientHandler(id, clientSocket, this, outgoingCapacity);
        activeHandlers.add(handler);
        clientExecutor.submit(handler);
      } catch (IOException ex) {
        if (running.get()) {
          logEvent("Accept error: " + ex.getMessage());
        }
      }
    }
  }

  private void rejectFullServer(Socket socket) {
    try (Socket s = socket;
        OutputStream out = s.getOutputStream()) {
      FrameCodec.writeFrame(
          out,
          Protocol.ChatMessage.of(
              Protocol.MessageType.ERROR, "server", "", "Server is full (max 50 clients)"));
    } catch (IOException ignored) {
      logEvent("Failed sending server-full error to rejected socket");
    }
  }

  boolean registerClient(String nick, ClientHandler handler) {
    if (clientsByKey.size() >= MAX_CLIENTS) {
      return false;
    }
    String key = Protocol.normalizeNickKey(nick);
    return clientsByKey.putIfAbsent(key, handler) == null;
  }

  synchronized boolean renameClient(String oldNick, String newNick, ClientHandler handler) {
    String newKey = Protocol.normalizeNickKey(newNick);
    if (clientsByKey.containsKey(newKey)) {
      return false;
    }
    String oldKey = Protocol.normalizeNickKey(oldNick);
    if (clientsByKey.get(oldKey) != handler) {
      return false;
    }
    clientsByKey.remove(oldKey);
    clientsByKey.put(newKey, handler);
    return true;
  }

  void unregisterClient(String nick, ClientHandler handler) {
    String key = Protocol.normalizeNickKey(nick);
    clientsByKey.remove(key, handler);
  }

  void onHandlerFinished(ClientHandler handler) {
    activeHandlers.remove(handler);
  }

  void broadcastChat(String fromNick, String text, ClientHandler excludeSender) {
    String clean = text == null ? "" : text;
    Protocol.ChatMessage packet =
        Protocol.ChatMessage.of(Protocol.MessageType.MSG, fromNick, "", clean);
    logEvent("MSG [" + fromNick + "]: " + clean);
    for (ClientHandler client : clientsByKey.values()) {
      if (client != excludeSender) {
        client.tryEnqueue(packet);
      }
    }
  }

  void broadcastSystem(String notice, ClientHandler exclude) {
    Protocol.ChatMessage packet =
        Protocol.ChatMessage.of(Protocol.MessageType.MSG, "server", "", notice);
    for (ClientHandler client : clientsByKey.values()) {
      if (client != exclude) {
        client.tryEnqueue(packet);
      }
    }
  }

  void sendPrivate(String fromNick, String targetNick, String text, ClientHandler sender) {
    if (targetNick == null || targetNick.isBlank()) {
      sender.tryEnqueue(
          Protocol.ChatMessage.of(
              Protocol.MessageType.ERROR, "server", fromNick, "Target nickname is required"));
      return;
    }
    String key = Protocol.normalizeNickKey(targetNick);
    ClientHandler recipient = clientsByKey.get(key);
    if (recipient == null) {
      sender.tryEnqueue(
          Protocol.ChatMessage.of(
              Protocol.MessageType.ERROR, "server", fromNick, "User not online: " + targetNick));
      return;
    }
    String body = text == null ? "" : text;
    recipient.tryEnqueue(
        Protocol.ChatMessage.of(
            Protocol.MessageType.PRIVATE, fromNick, recipient.nickname(), body));
    logEvent("PRIVATE " + fromNick + " -> " + recipient.nickname());
  }

  void sendOnlineList(ClientHandler requester) {
    List<String> names = new ArrayList<>();
    for (ClientHandler h : clientsByKey.values()) {
      String nick = h.nickname();
      if (nick != null) {
        names.add(nick);
      }
    }
    names.sort(Comparator.naturalOrder());
    requester.tryEnqueue(
        Protocol.ChatMessage.of(
            Protocol.MessageType.LIST, "server", requester.nickname(), String.join(", ", names)));
  }

  void logEvent(String line) {
    String entry = Instant.now() + " " + line + System.lineSeparator();
    synchronized (logLock) {
      try {
        Files.writeString(
            logPath,
            entry,
            StandardCharsets.UTF_8,
            StandardOpenOption.CREATE,
            StandardOpenOption.WRITE,
            StandardOpenOption.APPEND);
      } catch (IOException ex) {
        System.err.println("Failed writing server.log: " + ex.getMessage());
      }
    }
  }

  @Override
  public void close() {
    if (!running.compareAndSet(true, false)) {
      try {
        serverSocket.close();
      } catch (IOException ignored) {
        logEvent("Closed unused serverSocket: " + ignored.getMessage());
      }
      clientExecutor.close();
      return;
    }
    logEvent("SERVER STOP");
    try {
      serverSocket.close();
    } catch (IOException ignored) {
      logEvent("Error closing serverSocket: " + ignored.getMessage());
    }
    for (ClientHandler handler : List.copyOf(activeHandlers)) {
      handler.close();
    }
    clientExecutor.shutdown();
    try {
      if (!clientExecutor.awaitTermination(2L, TimeUnit.SECONDS)) {
        clientExecutor.shutdownNow();
      }
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      clientExecutor.shutdownNow();
    }
    if (acceptThread != null) {
      try {
        acceptThread.join(1000L);
      } catch (InterruptedException ex) {
        Thread.currentThread().interrupt();
      }
    }
  }
}
