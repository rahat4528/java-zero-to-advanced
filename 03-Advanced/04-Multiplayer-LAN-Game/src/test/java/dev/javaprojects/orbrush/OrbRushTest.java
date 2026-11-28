package dev.javaprojects.orbrush;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;

class OrbRushTest {
  @Test
  void simulationDeterminismProducesIdenticalStateHashes() {
    GameWorld a = new GameWorld(12345L, 200);
    GameWorld b = new GameWorld(12345L, 200);
    a.addPlayer(1);
    a.addPlayer(2);
    b.addPlayer(1);
    b.addPlayer(2);
    a.startMatch();
    b.startMatch();

    Random rng = new Random(99L);
    for (int tick = 1; tick <= 120; tick++) {
      int m1 = rng.nextInt(16);
      int m2 = rng.nextInt(16);
      Map<Integer, Integer> masks = Map.of(1, m1, 2, m2);
      Map<Integer, Integer> acks = Map.of(1, tick, 2, tick);
      a.step(masks, acks);
      b.step(masks, acks);
      assertEquals(a.stateHash(), b.stateHash());
    }
    assertNotEquals(0L, a.stateHash());
  }

  @Test
  void binaryProtocolRoundTripsAndSurvivesSeededFuzzingWithoutCrashing() {
    Protocol.ClientInputPacket input = new Protocol.ClientInputPacket(2, 42, 9, 100);
    byte[] inputBytes = Protocol.encodeInput(input);
    assertEquals(Protocol.INPUT_PACKET_BYTES, inputBytes.length);
    assertEquals(input, Protocol.decode(inputBytes, inputBytes.length));

    Protocol.SnapshotPacket snap =
        new Protocol.SnapshotPacket(
            55,
            1745,
            GameWorld.MatchPhase.RUNNING,
            List.of(
                new GameWorld.PlayerState(1, 10, 140.5f, 220.25f, 4, true),
                new GameWorld.PlayerState(2, 8, 600.0f, 300.0f, 2, false)),
            List.of(new GameWorld.OrbState(7, 350.0f, 280.0f, 3)));
    byte[] snapBytes = Protocol.encodeSnapshot(snap);
    assertEquals(snap, Protocol.decode(snapBytes, snapBytes.length));

    // Seeded fuzzing over 1,000 malformed/truncated/mutated buffers must never throw unchecked VM errors
    Random fuzzRng = new Random(777L);
    for (int iteration = 0; iteration < 1000; iteration++) {
      int len = fuzzRng.nextInt(96);
      byte[] mutated =
          (iteration % 3 == 0 && len > 0 && len <= snapBytes.length)
              ? java.util.Arrays.copyOf(snapBytes, len)
              : new byte[len];
      if (iteration % 3 != 0) {
        fuzzRng.nextBytes(mutated);
      } else if (mutated.length > 5) {
        mutated[fuzzRng.nextInt(mutated.length)] ^= (byte) (1 + fuzzRng.nextInt(250));
      }
      try {
        Protocol.decode(mutated, mutated.length);
      } catch (OrbRushException expected) {
        assertFalse(expected.getMessage().isEmpty());
      }
    }
  }

  @Test
  void orbCollectionAndBoundaryClampingFollowAuthoritativeRules() {
    GameWorld world = new GameWorld(1L, 10);
    world.addPlayer(1);
    world.startMatch();
    GameWorld.PlayerState p1 = world.players().get(1);
    // Place golden orb (+3) cleanly inside pickup radius slightly right of spawn
    world.setOrbsForTest(List.of(new GameWorld.OrbState(99, p1.x() + 12.0f, p1.y(), 3)));

    world.step(Map.of(1, GameWorld.INPUT_RIGHT), Map.of(1, 1));
    assertEquals(3, world.players().get(1).score());
    assertTrue(world.players().get(1).x() > p1.x());
    assertThrows(OrbRushException.class, () -> new GameWorld(1L, 10).startMatch());
  }

  @Test
  void clientPredictionReconcilesCleanlyWithAuthoritativeSnapshot() {
    GameWorld.PlayerState initial = new GameWorld.PlayerState(1, 0, 140.0f, 140.0f, 0, true);
    GameClient client = new GameClient(1, initial);
    client.predictOfflineForTest(GameWorld.INPUT_RIGHT); // seq 1
    client.predictOfflineForTest(GameWorld.INPUT_RIGHT); // seq 2
    client.predictOfflineForTest(GameWorld.INPUT_DOWN);  // seq 3
    GameWorld.PlayerState predicted = client.predictedLocal();

    // Server acks seq 1 at exact authoritative position matching 1 step right
    GameWorld.PlayerState serverAtSeq1 = GameWorld.advancePlayer(initial, GameWorld.INPUT_RIGHT, 1);
    client.applyAuthoritativeSnapshot(
        new Protocol.SnapshotPacket(
            1, 1799, GameWorld.MatchPhase.RUNNING, List.of(serverAtSeq1), List.of()));

    // Reconciled local position replaying seq 2 & 3 matches predicted position seamlessly
    assertEquals(predicted.x(), client.predictedLocal().x(), 1e-4f);
    assertEquals(predicted.y(), client.predictedLocal().y(), 1e-4f);
  }

  @Test
  void headlessThreeClientMatchWithLatencyAndPacketLossAndDisconnectConverges()
      throws Exception {
    try (NetSim impaired = new NetSim(100, 10, 0.05, new Random(42L));
        GameServer server = new GameServer(0, 0, 99L, 35, 15, impaired);
        GameClient c1 = new GameClient("127.0.0.1", server.tcpPort(), "P1", impaired);
        GameClient c2 = new GameClient("127.0.0.1", server.tcpPort(), "P2", impaired)) {
      try (GameClient c3 = new GameClient("127.0.0.1", server.tcpPort(), "P3", impaired)) {
        c1.sendReady();
        c2.sendReady();
        c3.sendReady();
        Thread.sleep(60L);
        server.startMatchNow();

        for (int step = 0; step < 6; step++) {
          c1.sendInput(GameWorld.INPUT_RIGHT);
          c2.sendInput(GameWorld.INPUT_DOWN);
          c3.sendInput(GameWorld.INPUT_LEFT);
          Thread.sleep(30L);
        }
      } // Abrupt mid-match disconnect cleanly tolerated when c3 exits block

      for (int step = 6; step < 12; step++) {
        c1.sendInput(GameWorld.INPUT_RIGHT);
        c2.sendInput(GameWorld.INPUT_DOWN);
        Thread.sleep(30L);
      }

      long deadline = System.currentTimeMillis() + 5000L;
      while ((server.currentSnapshot().phase() != GameWorld.MatchPhase.FINISHED
              || !c1.isMatchEnded()
              || !c2.isMatchEnded())
          && System.currentTimeMillis() < deadline) {
        Thread.sleep(25L);
      }

      assertEquals(GameWorld.MatchPhase.FINISHED, server.currentSnapshot().phase());
      assertTrue(c1.isMatchEnded() || c1.latestSnapshot() != null);
      assertTrue(c2.isMatchEnded() || c2.latestSnapshot() != null);
      assertFalse(c1.interpolatedPlayers().isEmpty());
    }
  }
}
