package dev.javaprojects.groupchat;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Per-client session handler pairing an incoming reader loop with a dedicated virtual-thread
 * writer draining a bounded outgoing queue. Slow clients whose queues fill are disconnected.
 */
public final class ClientHandler implements Runnable {
  private static final Protocol.ChatMessage POISON_PILL =
      Protocol.ChatMessage.of(Protocol.MessageType.BYE, "server", "", "__shutdown__");

  private final long clientId;
  private final Socket socket;
  private final ChatServer server;
  private final BlockingQueue<Protocol.ChatMessage> outgoing;
  private final AtomicBoolean closed = new AtomicBoolean(false);
  private volatile String nickname;

  /** Creates a handler with a bounded outgoing queue capacity. */
  public ClientHandler(long clientId, Socket socket, ChatServer server, int outgoingCapacity) {
    this.clientId = clientId;
    this.socket = Objects.requireNonNull(socket, "socket must not be null");
    this.server = Objects.requireNonNull(server, "server must not be null");
    this.outgoing = new ArrayBlockingQueue<>(outgoingCapacity);
  }

  /** Returns the current validated nickname, or {@code null} before handshake completes. */
  public String nickname() {
    return nickname;
  }

  /** Attempts non-blocking enqueue; disconnects slow clients if queue is full. */
  public boolean tryEnqueue(Protocol.ChatMessage message) {
    if (closed.get()) {
      return false;
    }
    boolean offered = outgoing.offer(message);
    if (!offered) {
      server.logEvent("Dropping slow client " + safeNick() + " (outgoing queue full)");
      close();
    }
    return offered;
  }

  /** Closes the client socket and stops reader/writer threads. */
  public void close() {
    if (closed.compareAndSet(false, true)) {
      outgoing.clear();
      outgoing.offer(POISON_PILL);
      try {
        socket.close();
      } catch (IOException ignored) {
        server.logEvent("Closed socket #" + clientId + " with notice: " + ignored.getMessage());
      }
    }
  }

  @Override
  public void run() {
    Thread writerThread = null;
    try (Socket sock = this.socket;
        InputStream in = new BufferedInputStream(sock.getInputStream());
        OutputStream out = new BufferedOutputStream(sock.getOutputStream())) {

      // Expect initial HELLO frame
      Protocol.ChatMessage first = FrameCodec.readFrame(in);
      if (first.type() != Protocol.MessageType.HELLO) {
        FrameCodec.writeFrame(
            out,
            Protocol.ChatMessage.of(Protocol.MessageType.ERROR, "server", "", "Expected hello"));
        return;
      }

      String candidateNick;
      try {
        candidateNick = Protocol.validateNickname(first.from());
      } catch (ChatException ex) {
        FrameCodec.writeFrame(
            out,
            Protocol.ChatMessage.of(Protocol.MessageType.ERROR, "server", "", ex.getMessage()));
        return;
      }

      if (!server.registerClient(candidateNick, this)) {
        FrameCodec.writeFrame(
            out,
            Protocol.ChatMessage.of(
                Protocol.MessageType.ERROR,
                "server",
                "",
                "Nickname already in use: " + candidateNick));
        return;
      }
      this.nickname = candidateNick;

      writerThread =
          Thread.ofVirtual()
              .name("chat-writer-" + clientId)
              .start(() -> runWriterLoop(out));

      tryEnqueue(
          Protocol.ChatMessage.of(
              Protocol.MessageType.HELLO,
              "server",
              candidateNick,
              "Welcome to group chat, " + candidateNick + "!"));
      server.broadcastSystem(candidateNick + " joined the room.", this);
      server.logEvent("JOIN " + candidateNick + " from " + sock.getRemoteSocketAddress());

      readCommandsLoop(in);
    } catch (EOFException eof) {
      server.logEvent("Client disconnected (EOF): " + safeNick());
    } catch (ChatException ex) {
      server.logEvent(
          "Dropping client " + safeNick() + " due to protocol error: " + ex.getMessage());
    } catch (IOException ex) {
      if (!closed.get()) {
        server.logEvent("IO close for " + safeNick() + ": " + ex.getMessage());
      }
    } finally {
      String leavingNick = this.nickname;
      close();
      if (writerThread != null) {
        try {
          writerThread.join(1000L);
        } catch (InterruptedException ie) {
          Thread.currentThread().interrupt();
        }
      }
      if (leavingNick != null) {
        server.unregisterClient(leavingNick, this);
        server.broadcastSystem(leavingNick + " left the room.", this);
        server.logEvent("LEAVE " + leavingNick);
      }
      server.onHandlerFinished(this);
    }
  }

  private void readCommandsLoop(InputStream in) throws IOException {
    while (!closed.get()) {
      Protocol.ChatMessage msg;
      try {
        msg = FrameCodec.readFrame(in);
      } catch (ChatException ex) {
        // Oversized frames must drop the client; malformed JSON sends error or drops safely
        String text = ex.getMessage() == null ? "" : ex.getMessage();
        if (text.contains("oversized") || text.contains("Invalid or oversized")) {
          throw ex;
        }
        tryEnqueue(
            Protocol.ChatMessage.of(
                Protocol.MessageType.ERROR, "server", safeNick(), "Invalid message: " + text));
        server.logEvent("Malformed frame from " + safeNick() + ": " + text);
        continue;
      }

      switch (msg.type()) {
        case MSG -> server.broadcastChat(this.nickname, msg.text(), this);
        case PRIVATE -> server.sendPrivate(this.nickname, msg.to(), msg.text(), this);
        case LIST -> server.sendOnlineList(this);
        case NICK -> handleNickChange(msg.text());
        case BYE -> {
          return;
        }
        case HELLO, ERROR ->
            tryEnqueue(
                Protocol.ChatMessage.of(
                    Protocol.MessageType.ERROR,
                    "server",
                    safeNick(),
                    "Unexpected message type: " + msg.type()));
        default -> {}
      }
    }
  }

  private void handleNickChange(String requested) {
    String validated;
    try {
      validated = Protocol.validateNickname(requested);
    } catch (ChatException ex) {
      tryEnqueue(
          Protocol.ChatMessage.of(
              Protocol.MessageType.ERROR, "server", safeNick(), ex.getMessage()));
      return;
    }
    String oldNick = this.nickname;
    if (server.renameClient(oldNick, validated, this)) {
      this.nickname = validated;
      tryEnqueue(
          Protocol.ChatMessage.of(
              Protocol.MessageType.NICK,
              "server",
              validated,
              "Nickname updated to " + validated));
      server.broadcastSystem(oldNick + " is now known as " + validated + ".", this);
      server.logEvent("NICK " + oldNick + " -> " + validated);
    } else {
      tryEnqueue(
          Protocol.ChatMessage.of(
              Protocol.MessageType.ERROR,
              "server",
              oldNick,
              "Nickname already in use: " + validated));
    }
  }

  private void runWriterLoop(OutputStream out) {
    try {
      while (!closed.get()) {
        Protocol.ChatMessage next = outgoing.take();
        if (next == POISON_PILL) {
          break;
        }
        FrameCodec.writeFrame(out, next);
      }
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
    } catch (IOException ex) {
      close();
    }
  }

  private String safeNick() {
    return nickname != null ? nickname : ("#" + clientId);
  }
}
