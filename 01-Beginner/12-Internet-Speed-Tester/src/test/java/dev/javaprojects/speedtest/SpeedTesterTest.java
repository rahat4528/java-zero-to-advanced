package dev.javaprojects.speedtest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SpeedTesterTest {
  private static final Clock FIXED_CLOCK =
      Clock.fixed(Instant.parse("2026-06-01T10:00:00Z"), ZoneOffset.UTC);

  @Test
  void computesFourMbpsForOneMillionBytesInTwoSecondsAndZeroBytesSafe() {
    assertEquals(4.0, SpeedCalculator.computeMbps(1_000_000L, 2_000_000_000L), 1e-9);
    assertEquals(0.0, SpeedCalculator.computeMbps(0L, 2_000_000_000L), 1e-9);
    assertEquals(0.0, SpeedCalculator.computeMbps(100L, 0L), 1e-9);
  }

  @Test
  void computesMinAvgMaxAndJitter() {
    // 10, 14, 12, 16, 10 ms -> diffs |4|, |2|, |4|, |6| = 16 / 4 = 4.0 ms jitter
    List<Long> samples = List.of(10_000_000L, 14_000_000L, 12_000_000L, 16_000_000L, 10_000_000L);
    SpeedCalculator.LatencyStats stats = SpeedCalculator.computeLatency(samples);
    assertEquals(10.0, stats.minMs(), 1e-6);
    assertEquals(12.4, stats.avgMs(), 1e-6);
    assertEquals(16.0, stats.maxMs(), 1e-6);
    assertEquals(4.0, stats.jitterMs(), 1e-6);
  }

  @Test
  void handlesTimeoutAndUnreachableHostErrorsCleanly(@TempDir Path dir) throws IOException {
    Config cfg = Config.load(null);
    HistoryStore store = new HistoryStore(dir.resolve("history.csv"));

    SpeedTestRunner timeoutRunner =
        new SpeedTestRunner(
            cfg,
            new FakeHttpGateway(
                List.of(), 0L, 0L, FakeHttpGateway.FailureMode.TIMEOUT),
            store,
            FIXED_CLOCK);
    SpeedTestException timeoutEx =
        assertThrows(SpeedTestException.class, () -> timeoutRunner.run("MOCK", null));
    assertTrue(timeoutEx.getMessage().contains("timed out"));

    SpeedTestRunner unreachableRunner =
        new SpeedTestRunner(
            cfg,
            new FakeHttpGateway(
                List.of(), 0L, 0L, FakeHttpGateway.FailureMode.UNREACHABLE_HOST),
            store,
            FIXED_CLOCK);
    SpeedTestException hostEx =
        assertThrows(SpeedTestException.class, () -> unreachableRunner.run("MOCK", null));
    assertTrue(hostEx.getMessage().contains("Unreachable host"));
  }

  @Test
  void appendsHistoryAndHandlesZeroByteDownload(@TempDir Path dir) throws IOException {
    Path historyFile = dir.resolve("history.csv");
    Config cfg =
        new Config(
            URI.create("https://example.invalid/ping"),
            URI.create("https://example.invalid/dl"),
            3,
            Duration.ofSeconds(5),
            Duration.ofSeconds(10));
    HistoryStore store = new HistoryStore(historyFile);

    SpeedTestRunner runner1 =
        new SpeedTestRunner(
            cfg,
            new FakeHttpGateway(
                List.of(10_000_000L, 12_000_000L, 14_000_000L),
                1_000_000L,
                2_000_000_000L,
                FakeHttpGateway.FailureMode.NONE),
            store,
            FIXED_CLOCK);
    HistoryStore.SpeedTestReport r1 = runner1.run("MOCK", null);
    assertEquals(4.0, r1.mbps(), 1e-6);

    SpeedTestRunner runner2 =
        new SpeedTestRunner(
            cfg,
            new FakeHttpGateway(
                List.of(10_000_000L), 0L, 1_000_000_000L, FakeHttpGateway.FailureMode.NONE),
            store,
            FIXED_CLOCK);
    HistoryStore.SpeedTestReport r2 = runner2.run("MOCK", null);
    assertEquals(0.0, r2.mbps(), 1e-9);

    List<String> lines = store.readLines();
    assertEquals(3, lines.size());
    assertTrue(lines.get(0).startsWith("timestamp,mode"));
    assertTrue(lines.get(1).contains("4.000"));
    assertTrue(lines.get(2).contains("0.000"));
  }
}
