package dev.javaprojects.groupchat;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Objects;

/**
 * Binary framing codec using a 4-byte big-endian payload length prefix capped at {@value
 * #MAX_FRAME_BYTES} bytes, reading full frames reliably via {@code DataInputStream.readFully}.
 */
public final class FrameCodec {
  /** Maximum permitted payload bytes per frame. */
  public static final int MAX_FRAME_BYTES = 4096;

  private FrameCodec() {}

  /** Writes a 4-byte big-endian length prefix followed by JSON payload bytes and flushes. */
  public static void writeFrame(OutputStream out, Protocol.ChatMessage message) throws IOException {
    Objects.requireNonNull(out, "out must not be null");
    byte[] payload = Protocol.encodeJson(message);
    if (payload.length > MAX_FRAME_BYTES) {
      throw new ChatException(
          "Outgoing frame exceeds max length " + MAX_FRAME_BYTES + ": " + payload.length);
    }
    DataOutputStream dos = new DataOutputStream(out);
    dos.writeInt(payload.length);
    dos.write(payload);
    dos.flush();
  }

  /**
   * Reads one complete frame from {@code in} across arbitrary partial TCP reads, throwing
   * {@link EOFException} on clean end-of-stream and {@link ChatException} on invalid length or
   * malformed JSON.
   */
  public static Protocol.ChatMessage readFrame(InputStream in) throws IOException {
    Objects.requireNonNull(in, "in must not be null");
    DataInputStream dis = new DataInputStream(in);
    int length = dis.readInt();
    if (length <= 0 || length > MAX_FRAME_BYTES) {
      throw new ChatException("Invalid or oversized frame length: " + length);
    }
    byte[] buf = new byte[length];
    dis.readFully(buf);
    return Protocol.decodeJson(buf);
  }
}
