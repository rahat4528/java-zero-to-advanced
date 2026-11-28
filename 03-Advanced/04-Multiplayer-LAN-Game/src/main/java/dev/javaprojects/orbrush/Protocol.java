package dev.javaprojects.orbrush;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Big-endian versioned binary UDP codec ({@code MAGIC = 0x4F52}, {@code VERSION = 1}) encoding
 * client input packets and server arena snapshots cleanly while rejecting malformed/truncated fuzz
 * packets without throwing unchecked VM errors.
 */
public final class Protocol {
  public static final short MAGIC = 0x4F52;
  public static final byte VERSION = 1;
  public static final byte MSG_INPUT = 1;
  public static final byte MSG_SNAPSHOT = 2;
  public static final int INPUT_PACKET_BYTES = 14;
  public static final int MAX_PLAYERS = 4;
  public static final int MAX_ORBS = 32;

  /** UDP datagram from client -> server holding player id, input sequence, bitmask, and tick. */
  public record ClientInputPacket(int playerId, int sequence, int inputMask, int clientTick) {}

  /** UDP datagram from server -> clients holding authoritative state and last acked inputs. */
  public record SnapshotPacket(
      int serverTick,
      int remainingTicks,
      GameWorld.MatchPhase phase,
      List<GameWorld.PlayerState> players,
      List<GameWorld.OrbState> orbs) {
    /** Creates immutable copies of entity lists cleanly. */
    public SnapshotPacket {
      Objects.requireNonNull(phase, "phase");
      players = players == null ? List.of() : List.copyOf(players);
      orbs = orbs == null ? List.of() : List.copyOf(orbs);
    }
  }

  private Protocol() {}

  /** Serializes a 14-byte big-endian client input packet. */
  public static byte[] encodeInput(ClientInputPacket pkt) {
    Objects.requireNonNull(pkt, "pkt");
    ByteBuffer buf = ByteBuffer.allocate(INPUT_PACKET_BYTES).order(ByteOrder.BIG_ENDIAN);
    buf.putShort(MAGIC);
    buf.put(VERSION);
    buf.put(MSG_INPUT);
    buf.put((byte) pkt.playerId());
    buf.putInt(pkt.sequence());
    buf.put((byte) pkt.inputMask());
    buf.putInt(pkt.clientTick());
    return buf.array();
  }

  /** Serializes an authoritative server arena snapshot cleanly in big-endian byte order. */
  public static byte[] encodeSnapshot(SnapshotPacket snap) {
    Objects.requireNonNull(snap, "snap");
    if (snap.players().size() > MAX_PLAYERS || snap.orbs().size() > MAX_ORBS) {
      throw new OrbRushException("Snapshot exceeds bounded player/orb limits");
    }
    int byteSize = 15 + (snap.players().size() * 18) + (snap.orbs().size() * 13);
    ByteBuffer buf = ByteBuffer.allocate(byteSize).order(ByteOrder.BIG_ENDIAN);
    buf.putShort(MAGIC);
    buf.put(VERSION);
    buf.put(MSG_SNAPSHOT);
    buf.put((byte) snap.players().size());
    buf.putInt(snap.serverTick());
    buf.putInt(snap.remainingTicks());
    buf.put((byte) snap.phase().ordinal());
    for (GameWorld.PlayerState p : snap.players()) {
      buf.put((byte) p.id());
      buf.putInt(p.lastAckSeq());
      buf.putFloat(p.x());
      buf.putFloat(p.y());
      buf.putInt(p.score());
      buf.put((byte) (p.connected() ? 1 : 0));
    }
    buf.put((byte) snap.orbs().size());
    for (GameWorld.OrbState orb : snap.orbs()) {
      buf.putInt(orb.id());
      buf.putFloat(orb.x());
      buf.putFloat(orb.y());
      buf.put((byte) orb.value());
    }
    return buf.array();
  }

  /**
   * Decodes and strictly validates incoming UDP datagram bytes, throwing {@link OrbRushException}
   * on bad magic, version mismatch, negative/overflow counts, or truncated length.
   */
  public static Object decode(byte[] data, int length) {
    if (data == null || length < 4 || length > data.length) {
      throw new OrbRushException("Packet too short or invalid length: " + length);
    }
    ByteBuffer buf = ByteBuffer.wrap(data, 0, length).order(ByteOrder.BIG_ENDIAN);
    short magic = buf.getShort();
    if (magic != MAGIC) {
      throw new OrbRushException("Invalid protocol magic: " + magic);
    }
    byte version = buf.get();
    if (version != VERSION) {
      throw new OrbRushException("Unsupported protocol version: " + version);
    }
    byte msgType = buf.get();
    return switch (msgType) {
      case MSG_INPUT -> decodeInput(buf);
      case MSG_SNAPSHOT -> decodeSnapshot(buf);
      default -> throw new OrbRushException("Unknown packet type: " + msgType);
    };
  }

  private static ClientInputPacket decodeInput(ByteBuffer buf) {
    if (buf.remaining() < INPUT_PACKET_BYTES - 4) {
      throw new OrbRushException("Truncated INPUT packet");
    }
    int playerId = Byte.toUnsignedInt(buf.get());
    int seq = buf.getInt();
    int mask = Byte.toUnsignedInt(buf.get());
    int clientTick = buf.getInt();
    if (playerId < 1 || playerId > MAX_PLAYERS) {
      throw new OrbRushException("Invalid player id in INPUT packet: " + playerId);
    }
    return new ClientInputPacket(playerId, seq, mask, clientTick);
  }

  private static SnapshotPacket decodeSnapshot(ByteBuffer buf) {
    if (buf.remaining() < 11) {
      throw new OrbRushException("Truncated SNAPSHOT header");
    }
    int playerCount = Byte.toUnsignedInt(buf.get());
    int serverTick = buf.getInt();
    int remainingTicks = buf.getInt();
    int phaseOrdinal = Byte.toUnsignedInt(buf.get());
    GameWorld.MatchPhase[] phases = GameWorld.MatchPhase.values();
    if (phaseOrdinal >= phases.length) {
      throw new OrbRushException("Invalid match phase ordinal: " + phaseOrdinal);
    }
    if (playerCount > MAX_PLAYERS) {
      throw new OrbRushException("Too many players in SNAPSHOT: " + playerCount);
    }
    int requiredPlayerBytes = playerCount * 18;
    if (buf.remaining() < requiredPlayerBytes + 1) {
      throw new OrbRushException("Truncated player list in SNAPSHOT");
    }
    final List<GameWorld.PlayerState> players = new ArrayList<>(playerCount);
    for (int idx = 0; idx < playerCount; idx++) {
      int pid = Byte.toUnsignedInt(buf.get());
      int ackSeq = buf.getInt();
      float px = buf.getFloat();
      float py = buf.getFloat();
      int score = buf.getInt();
      boolean connected = buf.get() != 0;
      if (!Float.isFinite(px) || !Float.isFinite(py)) {
        throw new OrbRushException("Non-finite coordinates in SNAPSHOT");
      }
      players.add(new GameWorld.PlayerState(pid, ackSeq, px, py, score, connected));
    }
    int orbCount = Byte.toUnsignedInt(buf.get());
    if (orbCount > MAX_ORBS || buf.remaining() < orbCount * 13) {
      throw new OrbRushException("Invalid or truncated orb table in SNAPSHOT: " + orbCount);
    }
    final List<GameWorld.OrbState> orbs = new ArrayList<>(orbCount);
    for (int idx = 0; idx < orbCount; idx++) {
      int oid = buf.getInt();
      float ox = buf.getFloat();
      float oy = buf.getFloat();
      int val = Byte.toUnsignedInt(buf.get());
      if (!Float.isFinite(ox) || !Float.isFinite(oy)) {
        throw new OrbRushException("Non-finite orb coordinates in SNAPSHOT");
      }
      orbs.add(new GameWorld.OrbState(oid, ox, oy, val));
    }
    return new SnapshotPacket(serverTick, remainingTicks, phases[phaseOrdinal], players, orbs);
  }
}
