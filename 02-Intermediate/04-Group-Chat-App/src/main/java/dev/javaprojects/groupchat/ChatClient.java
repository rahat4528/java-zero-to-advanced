package dev.javaprojects.groupchat;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Threaded TCP chat client separating socket reads onto a dedicated reader thread so incoming
 * messages do not block or corrupt user console input.
 */
public final class ChatClient implements AutoCloseable {
  private final Socket socket;
  private final InputStream in;
  private final OutputStream out;
  private final Consumer<Protocol.ChatMessage> listener;
  private final AtomicBoolean closed = new AtomicBoolean(false);
  private final Object writeLock = new Object();
  private final Thread readerThread;
  private volatile String nickname;

  private ChatClient(
      Socket socket, String nickname, Consumer<Protocol.ChatMessage> listener) throws IOException {
    this.socket = Objects.requireNonNull(socket, "socket must not be null");
    this.nickname = Protocol.validateNickname(nickname);
    this.listener = Objects.requireNonNull(listener, "listener must not be null");
    this.in = new BufferedInputStream(socket.getInputStream());
    this.out = new BufferedOutputStream(socket.getOutputStream());

    FrameCodec.writeFrame(
        out, Protocol.ChatMessage.of(Protocol.MessageType.HELLO, this.nickname, "", ""));
    Protocol.ChatMessage reply = FrameCodec.readFrame(in);
    if (reply.type() == Protocol.MessageType.ERROR) {
      close();
      throw new ChatException("Server rejected login: " + reply.text());
    }
    listener.accept(reply);

    this.readerThread =
        Thread.ofVirtual().name("client-reader-" + this.nickname).start(this::readLoop);
  }

  /** Connects to {@code host}:{@code port}, completes HELLO handshake, and starts reader loop. */
  public static ChatClient connect(
      String host, int port, String nickname, Consumer<Protocol.ChatMessage> listener)
      throws IOException {
    Socket s = new Socket(host, port);
    try {
      return new ChatClient(s, nickname, listener);
    } catch (IOException | RuntimeException ex) {
      try {
        s.close();
      } catch (IOException suppressed) {
        ex.addSuppressed(suppressed);
      }
      throw ex;
    }
  }

  /**
   * Sends raw console text or slash command ({@code /w}, {@code /list}, {@code /nick}, {@code
   * /quit}).
   */
  public void sendCommandOrMessage(String line) throws IOException {
    if (line == null || line.isBlank()) {
      return;
    }
    String trimmed = line.trim();
    if ("/list".equals(trimmed)) {
      sendFrame(Protocol.ChatMessage.of(Protocol.MessageType.LIST, nickname, "", ""));
      return;
    }
    if ("/quit".equals(trimmed)) {
      sendFrame(Protocol.ChatMessage.of(Protocol.MessageType.BYE, nickname, "", ""));
      close();
      return;
    }
    if (trimmed.startsWith("/nick ")) {
      String newNick = trimmed.substring(6).trim();
      sendFrame(Protocol.ChatMessage.of(Protocol.MessageType.NICK, nickname, "", newNick));
      return;
    }
    if (trimmed.startsWith("/w ")) {
      String rest = trimmed.substring(3).trim();
      int space = rest.indexOf(' ');
      if (space <= 0) {
        throw new ChatException("Usage: /w <nick> <message>");
      }
      String target = rest.substring(0, space).trim();
      String body = rest.substring(space + 1).trim();
      sendFrame(Protocol.ChatMessage.of(Protocol.MessageType.PRIVATE, nickname, target, body));
      return;
    }
    sendFrame(Protocol.ChatMessage.of(Protocol.MessageType.MSG, nickname, "", line));
  }

  /** Sends a framed protocol packet synchronized across writers. */
  public void sendFrame(Protocol.ChatMessage message) throws IOException {
    synchronized (writeLock) {
      FrameCodec.writeFrame(out, message);
    }
  }

  /** Returns the current client nickname. */
  public String nickname() {
    return nickname;
  }

  private void readLoop() {
    try {
      while (!closed.get()) {
        Protocol.ChatMessage msg = FrameCodec.readFrame(in);
        if (msg.type() == Protocol.MessageType.NICK && "server".equals(msg.from())) {
          if (msg.to() != null && !msg.to().isBlank()) {
            this.nickname = msg.to();
          }
        }
        listener.accept(msg);
      }
    } catch (EOFException ignored) {
      close();
    } catch (IOException | ChatException ex) {
      if (!closed.get()) {
        listener.accept(
            Protocol.ChatMessage.of(
                Protocol.MessageType.ERROR,
                "client",
                nickname,
                "Disconnected: " + ex.getMessage()));
        close();
      }
    }
  }

  @Override
  public void close() {
    if (closed.compareAndSet(false, true)) {
      try {
        socket.close();
      } catch (IOException ignored) {
        // Closing cleanly
      }
      if (readerThread != null && Thread.currentThread() != readerThread) {
        try {
          readerThread.join(1000L);
        } catch (InterruptedException ex) {
          Thread.currentThread().interrupt();
        }
      }
    }
  }
}
