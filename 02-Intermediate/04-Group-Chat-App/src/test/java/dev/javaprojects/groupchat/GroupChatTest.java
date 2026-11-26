package dev.javaprojects.groupchat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GroupChatTest {
  private static Protocol.ChatMessage awaitMatch(
      BlockingQueue<Protocol.ChatMessage> inbox,
      Protocol.MessageType type,
      String substring)
      throws InterruptedException {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
    while (System.nanoTime() < deadline) {
      Protocol.ChatMessage msg = inbox.poll(500, TimeUnit.MILLISECONDS);
      if (msg != null
          && msg.type() == type
          && (substring == null || (msg.text() != null && msg.text().contains(substring)))) {
        return msg;
      }
    }
    throw new AssertionError("Timed out awaiting " + type + " containing '" + substring + "'");
  }

  @Test
  void readsFramesAcrossByteByByteAndCoalescedChunksAndRejectsOversizedFrame()
      throws IOException {
    ByteArrayOutputStream raw = new ByteArrayOutputStream();
    Protocol.ChatMessage m1 = Protocol.ChatMessage.of(Protocol.MessageType.MSG, "alice", "", "hi");
    Protocol.ChatMessage m2 =
        Protocol.ChatMessage.of(Protocol.MessageType.PRIVATE, "bob", "alice", "secret");
    FrameCodec.writeFrame(raw, m1);
    FrameCodec.writeFrame(raw, m2);
    byte[] combined = raw.toByteArray();

    // Custom InputStream yielding 1 byte at a time across both frames
    InputStream oneByteAtATime =
        new InputStream() {
          private int pos;

          @Override
          public int read() {
            return pos < combined.length ? (combined[pos++] & 0xFF) : -1;
          }

          @Override
          public int read(byte[] b, int off, int len) {
            if (pos >= combined.length) {
              return -1;
            }
            b[off] = combined[pos++];
            return 1;
          }
        };

    assertEquals("hi", FrameCodec.readFrame(oneByteAtATime).text());
    assertEquals("secret", FrameCodec.readFrame(oneByteAtATime).text());

    // Coalesced reads also succeed
    ByteArrayInputStream coalesced = new ByteArrayInputStream(combined);
    assertEquals("hi", FrameCodec.readFrame(coalesced).text());
    assertEquals("secret", FrameCodec.readFrame(coalesced).text());

    // Oversized length prefix (> 4096 bytes) rejected immediately
    ByteArrayOutputStream oversized = new ByteArrayOutputStream();
    new DataOutputStream(oversized).writeInt(FrameCodec.MAX_FRAME_BYTES + 1);
    oversized.write(new byte[32]);
    assertThrows(
        ChatException.class,
        () -> FrameCodec.readFrame(new ByteArrayInputStream(oversized.toByteArray())));
  }

  @Test
  void integrationBroadcastPrivateNickUniquenessAbruptDisconnectAndBadJson(@TempDir Path dir)
      throws Exception {
    Path logPath = dir.resolve("server.log");
    try (ChatServer server = new ChatServer(0, logPath)) {
      server.start();
      int port = server.localPort();

      BlockingQueue<Protocol.ChatMessage> aliceInbox = new LinkedBlockingQueue<>();
      BlockingQueue<Protocol.ChatMessage> bobInbox = new LinkedBlockingQueue<>();
      BlockingQueue<Protocol.ChatMessage> carolInbox = new LinkedBlockingQueue<>();

      try (ChatClient alice = ChatClient.connect("127.0.0.1", port, "Alice", aliceInbox::add);
          ChatClient bob = ChatClient.connect("127.0.0.1", port, "Bob", bobInbox::add)) {
        try (ChatClient carol =
            ChatClient.connect("127.0.0.1", port, "Carol", carolInbox::add)) {
          assertEquals("Carol", carol.nickname());

          // Case-insensitive duplicate nick rejected
          assertThrows(
              ChatException.class,
              () -> ChatClient.connect("127.0.0.1", port, "alice", m -> {}));

          // Broadcast from Alice reaches Bob and Carol, never Alice
          alice.sendCommandOrMessage("hello team");
          Protocol.ChatMessage bobGot =
              awaitMatch(bobInbox, Protocol.MessageType.MSG, "hello team");
          Protocol.ChatMessage carolGot =
              awaitMatch(carolInbox, Protocol.MessageType.MSG, "hello team");
          assertEquals("Alice", bobGot.from());
          assertEquals("Alice", carolGot.from());
          assertFalse(
              aliceInbox.stream().anyMatch(m -> "hello team".equals(m.text())),
              "Broadcast must not echo back to sender");

          // Private message reaches only Bob, not Carol
          alice.sendCommandOrMessage("/w Bob whisper-42");
          Protocol.ChatMessage priv =
              awaitMatch(bobInbox, Protocol.MessageType.PRIVATE, "whisper-42");
          assertEquals("Alice", priv.from());
          Thread.sleep(100);
          assertFalse(carolInbox.stream().anyMatch(m -> "whisper-42".equals(m.text())));

          // /list reports online users
          bob.sendCommandOrMessage("/list");
          Protocol.ChatMessage listMsg = awaitMatch(bobInbox, Protocol.MessageType.LIST, "Alice");
          assertTrue(listMsg.text().contains("Bob"));
          assertTrue(listMsg.text().contains("Carol"));

          // Raw socket sends malformed JSON and oversized frame; server survives cleanly
          try (Socket badSock = new Socket("127.0.0.1", port)) {
            OutputStream rawOut = badSock.getOutputStream();
            FrameCodec.writeFrame(
                rawOut, Protocol.ChatMessage.of(Protocol.MessageType.HELLO, "Mallory", "", ""));
            // Send malformed JSON length-prefixed frame
            byte[] invalidJson = "{not_json!".getBytes(StandardCharsets.UTF_8);
            DataOutputStream dos = new DataOutputStream(rawOut);
            dos.writeInt(invalidJson.length);
            dos.write(invalidJson);
            dos.flush();
            // Follow with oversized length frame -> server drops client cleanly
            dos.writeInt(5000);
            dos.flush();
          }

          // Healthy client Bob can still broadcast after attacker sent malformed/oversized frames
          bob.sendCommandOrMessage("still alive");
          awaitMatch(aliceInbox, Protocol.MessageType.MSG, "still alive");
        }
        // Exiting inner try-with-resources disconnects Carol -> room announces departure
        awaitMatch(aliceInbox, Protocol.MessageType.MSG, "Carol left the room.");
      }
      assertTrue(Files.exists(logPath));
      String logs = Files.readString(logPath, StandardCharsets.UTF_8);
      assertTrue(logs.contains("JOIN Alice"));
      assertTrue(logs.contains("PRIVATE Alice -> Bob"));
    }
  }

  @Test
  void dropsSlowClientWhenBoundedQueueOverflows(@TempDir Path dir) throws IOException {
    Path logPath = dir.resolve("slow.log");
    try (ChatServer server = new ChatServer(0, logPath, 2);
        Socket s = new Socket()) {
      ClientHandler slow = new ClientHandler(99L, s, server, 2);
      assertTrue(
          slow.tryEnqueue(Protocol.ChatMessage.of(Protocol.MessageType.MSG, "a", "", "1")));
      assertTrue(
          slow.tryEnqueue(Protocol.ChatMessage.of(Protocol.MessageType.MSG, "a", "", "2")));
      // 3rd queued message overflows capacity 2 and disconnects slow client cleanly
      assertFalse(
          slow.tryEnqueue(Protocol.ChatMessage.of(Protocol.MessageType.MSG, "a", "", "3")));
    }
  }
}
