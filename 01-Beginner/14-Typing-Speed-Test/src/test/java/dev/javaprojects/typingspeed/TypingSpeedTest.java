package dev.javaprojects.typingspeed;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TypingSpeedTest {
  @Test
  void computesSixtyWpmForThreeHundredCharsInSixtySeconds() {
    assertEquals(60.0, TypingMetrics.computeWpm(300, 60_000_000_000L), 1e-9);
    assertEquals(0.0, TypingMetrics.computeWpm(0, 60_000_000_000L), 1e-9);
    assertEquals(0.0, TypingMetrics.computeWpm(100, 0L), 1e-9);
  }

  @Test
  void computesAccuracyAndListsMistakesIncludingEmptyAndExtraChars() {
    TypingMetrics.AccuracyResult twoWrong =
        TypingMetrics.computeAccuracy("abcdefghij", "abXdeYghij");
    assertEquals(80.0, twoWrong.accuracyPercent(), 1e-9);
    assertEquals(2, twoWrong.mistakes().size());

    TypingMetrics.AccuracyResult emptyTyped = TypingMetrics.computeAccuracy("hello", "");
    assertEquals(0.0, emptyTyped.accuracyPercent(), 1e-9);
    assertEquals(5, emptyTyped.mistakes().size());

    TypingMetrics.AccuracyResult extra = TypingMetrics.computeAccuracy("hi", "hixx");
    assertEquals(50.0, extra.accuracyPercent(), 1e-9);
    assertEquals(2, extra.mistakes().size());
    assertTrue(extra.mistakes().get(0).format().contains("Extra character"));
  }

  @Test
  void fakeClockDeterministicallyComputesOutcome() {
    AtomicLong nanos = new AtomicLong(1_000_000_000L);
    TimeSource fakeClock = nanos::get;
    long start = fakeClock.nanoTime();
    nanos.addAndGet(30_000_000_000L); // 30 seconds -> 0.5 minutes
    long end = fakeClock.nanoTime();

    // 150 chars in 0.5 min = (150/5)/0.5 = 60 WPM
    String passage = "a".repeat(150);
    TypingMetrics.TypingOutcome outcome = TypingMetrics.evaluate(passage, passage, start, end);
    assertEquals(60.0, outcome.wpm(), 1e-9);
    assertEquals(100.0, outcome.accuracy().accuracyPercent(), 1e-9);
  }

  @Test
  void missingPassagesFileThrowsAndScoresPersistBestScore(@TempDir Path dir) throws IOException {
    assertThrows(
        TypingTestException.class,
        () -> PassageRepository.loadFromFile(dir.resolve("missing.txt")));

    PassageRepository bundled = PassageRepository.loadDefaultOrFile(null);
    assertEquals(4, bundled.byDifficulty(Difficulty.EASY).size());
    assertEquals(4, bundled.byDifficulty(Difficulty.MEDIUM).size());
    assertEquals(4, bundled.byDifficulty(Difficulty.HARD).size());

    ScoreStore store = new ScoreStore(dir.resolve("scores.csv"));
    store.append(new ScoreStore.ScoreEntry(Instant.parse("2026-01-01T10:00:00Z"),
        Difficulty.EASY, 52.5, 95.0, 18.0));
    store.append(new ScoreStore.ScoreEntry(Instant.parse("2026-01-01T10:05:00Z"),
        Difficulty.MEDIUM, 71.2, 98.0, 14.0));
    assertEquals(71.2, store.bestScore().orElseThrow().wpm(), 1e-6);
  }
}
