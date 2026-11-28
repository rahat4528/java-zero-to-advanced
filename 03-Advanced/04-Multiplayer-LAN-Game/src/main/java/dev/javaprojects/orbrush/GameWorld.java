package dev.javaprojects.orbrush;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;

/**
 * Deterministic fixed-step simulation (800x600 arena, 30 Hz, 60 s duration) for Orb Rush,
 * completely free of Swing/socket code and sharing exact physics math with client prediction.
 */
public final class GameWorld {
  public static final float ARENA_WIDTH = 800.0f;
  public static final float ARENA_HEIGHT = 600.0f;
  public static final int TICK_HZ = 30;
  public static final int MATCH_DURATION_SECONDS = 60;
  public static final int TOTAL_MATCH_TICKS = TICK_HZ * MATCH_DURATION_SECONDS;
  public static final float PLAYER_RADIUS = 16.0f;
  public static final float ORB_RADIUS = 10.0f;
  public static final float PLAYER_SPEED_PX_PER_SEC = 240.0f;
  public static final int TARGET_ORB_COUNT = 8;

  public static final int INPUT_UP = 1;
  public static final int INPUT_DOWN = 1 << 1;
  public static final int INPUT_LEFT = 1 << 2;
  public static final int INPUT_RIGHT = 1 << 3;

  /** Lifecycle stages of an Orb Rush match. */
  public enum MatchPhase {
    LOBBY,
    RUNNING,
    FINISHED
  }

  /** Immutable snapshot of one player inside the arena. */
  public record PlayerState(
      int id, int lastAckSeq, float x, float y, int score, boolean connected) {}

  /** Immutable snapshot of a collectible energy orb inside the arena. */
  public record OrbState(int id, float x, float y, int value) {}

  private final Random rng;
  private final Map<Integer, PlayerState> players = new LinkedHashMap<>();
  private final List<OrbState> orbs = new ArrayList<>();
  private MatchPhase phase = MatchPhase.LOBBY;
  private int serverTick;
  private int remainingTicks;
  private int nextOrbId = 1;

  /** Creates a seeded deterministic arena world supporting 2–4 players. */
  public GameWorld(long seed, int matchTicks) {
    this.rng = new Random(seed);
    this.remainingTicks = Math.max(1, matchTicks);
  }

  /** Registers or updates a player slot (`1..4`) at balanced corner spawn coordinates. */
  public void addPlayer(int playerId) {
    if (playerId < 1 || playerId > 4) {
      throw new OrbRushException("Player id must be 1..4: " + playerId);
    }
    float spawnX = (playerId % 2 == 1) ? 140.0f : ARENA_WIDTH - 140.0f;
    float spawnY = (playerId <= 2) ? 140.0f : ARENA_HEIGHT - 140.0f;
    players.put(playerId, new PlayerState(playerId, 0, spawnX, spawnY, 0, true));
  }

  /** Marks a disconnected player without halting the remaining arena match. */
  public void disconnectPlayer(int playerId) {
    PlayerState existing = players.get(playerId);
    if (existing != null) {
      players.put(
          playerId,
          new PlayerState(
              existing.id(),
              existing.lastAckSeq(),
              existing.x(),
              existing.y(),
              existing.score(),
              false));
    }
  }

  /** Transitions lobby into active simulation and populates initial orbs cleanly. */
  public void startMatch() {
    if (players.isEmpty()) {
      throw new OrbRushException("Cannot start match with zero players");
    }
    this.phase = MatchPhase.RUNNING;
    this.serverTick = 0;
    refillOrbs();
  }

  /** Executes exactly one deterministic 30 Hz step given per-player bitmask & last ack seq. */
  public void step(Map<Integer, Integer> inputMasks, Map<Integer, Integer> ackSeqs) {
    Objects.requireNonNull(inputMasks, "inputMasks");
    Objects.requireNonNull(ackSeqs, "ackSeqs");
    if (phase != MatchPhase.RUNNING) {
      return;
    }
    serverTick++;

    final List<Integer> orderedIds = new ArrayList<>(players.keySet());
    orderedIds.sort(Integer::compareTo);
    for (Integer id : orderedIds) {
      PlayerState prev = players.get(id);
      if (!prev.connected()) {
        continue;
      }
      int mask = inputMasks.getOrDefault(id, 0);
      int ackSeq = ackSeqs.getOrDefault(id, prev.lastAckSeq());
      PlayerState moved = advancePlayer(prev, mask, ackSeq);
      players.put(id, moved);
    }

    // Collect orbs deterministically in player id order
    final float collectRadiusSq = (PLAYER_RADIUS + ORB_RADIUS) * (PLAYER_RADIUS + ORB_RADIUS);
    for (Integer id : orderedIds) {
      PlayerState player = players.get(id);
      if (!player.connected()) {
        continue;
      }
      int gained = 0;
      for (int idx = orbs.size() - 1; idx >= 0; idx--) {
        OrbState orb = orbs.get(idx);
        float dx = player.x() - orb.x();
        float dy = player.y() - orb.y();
        if ((dx * dx) + (dy * dy) <= collectRadiusSq) {
          gained += orb.value();
          orbs.remove(idx);
        }
      }
      if (gained > 0) {
        players.put(
            id,
            new PlayerState(
                player.id(),
                player.lastAckSeq(),
                player.x(),
                player.y(),
                player.score() + gained,
                true));
      }
    }

    refillOrbs();
    remainingTicks--;
    if (remainingTicks <= 0) {
      remainingTicks = 0;
      phase = MatchPhase.FINISHED;
    }
  }

  /** Pure movement integrator shared identically by server simulation & client prediction. */
  public static PlayerState advancePlayer(PlayerState state, int inputMask, int ackSeq) {
    float dx = 0.0f;
    float dy = 0.0f;
    if ((inputMask & INPUT_UP) != 0) {
      dy -= 1.0f;
    }
    if ((inputMask & INPUT_DOWN) != 0) {
      dy += 1.0f;
    }
    if ((inputMask & INPUT_LEFT) != 0) {
      dx -= 1.0f;
    }
    if ((inputMask & INPUT_RIGHT) != 0) {
      dx += 1.0f;
    }
    if (dx != 0.0f && dy != 0.0f) {
      float invSqrt2 = 0.70710677f;
      dx *= invSqrt2;
      dy *= invSqrt2;
    }
    float dt = 1.0f / TICK_HZ;
    float nx =
        clamp(
            state.x() + dx * PLAYER_SPEED_PX_PER_SEC * dt,
            PLAYER_RADIUS,
            ARENA_WIDTH - PLAYER_RADIUS);
    float ny =
        clamp(
            state.y() + dy * PLAYER_SPEED_PX_PER_SEC * dt,
            PLAYER_RADIUS,
            ARENA_HEIGHT - PLAYER_RADIUS);
    return new PlayerState(state.id(), ackSeq, nx, ny, state.score(), state.connected());
  }

  private void refillOrbs() {
    while (orbs.size() < TARGET_ORB_COUNT) {
      float ox = 36.0f + rng.nextFloat() * (ARENA_WIDTH - 72.0f);
      float oy = 36.0f + rng.nextFloat() * (ARENA_HEIGHT - 72.0f);
      int val = rng.nextInt(5) == 0 ? 3 : 1;
      orbs.add(new OrbState(nextOrbId++, ox, oy, val));
    }
  }

  private static float clamp(float val, float min, float max) {
    return Math.max(min, Math.min(max, val));
  }

  /** Forces exact orb placements cleanly inside deterministic collision tests. */
  void setOrbsForTest(List<OrbState> fixedOrbs) {
    orbs.clear();
    orbs.addAll(fixedOrbs);
  }

  /** Builds a canonical wire snapshot of current authoritative arena state. */
  public Protocol.SnapshotPacket toSnapshot() {
    List<PlayerState> sortedPlayers =
        players.values().stream().sorted(Comparator.comparingInt(PlayerState::id)).toList();
    return new Protocol.SnapshotPacket(serverTick, remainingTicks, phase, sortedPlayers, orbs);
  }

  /** Computes deterministic 64-bit FNV-1a state hash for replay/lockstep tests. */
  public long stateHash() {
    long h = 0xcbf29ce484222325L;
    h = mixInt(h, serverTick);
    h = mixInt(h, remainingTicks);
    h = mixInt(h, phase.ordinal());
    for (PlayerState p : players.values().stream().sorted(Comparator.comparingInt(PlayerState::id)).toList()) {
      h = mixInt(h, p.id());
      h = mixInt(h, Float.floatToIntBits(p.x()));
      h = mixInt(h, Float.floatToIntBits(p.y()));
      h = mixInt(h, p.score());
      h = mixInt(h, p.connected() ? 1 : 0);
    }
    for (OrbState o : orbs) {
      h = mixInt(h, o.id());
      h = mixInt(h, Float.floatToIntBits(o.x()));
      h = mixInt(h, Float.floatToIntBits(o.y()));
      h = mixInt(h, o.value());
    }
    return h;
  }

  private static long mixInt(long hash, int value) {
    long mixed = hash ^ (value & 0xFFFFFFFFL);
    return mixed * 0x100000001b3L;
  }

  public MatchPhase phase() {
    return phase;
  }

  public int serverTick() {
    return serverTick;
  }

  public int remainingTicks() {
    return remainingTicks;
  }

  public Map<Integer, PlayerState> players() {
    return Map.copyOf(players);
  }

  public List<OrbState> orbs() {
    return List.copyOf(orbs);
  }
}
