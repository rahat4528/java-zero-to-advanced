package dev.javaprojects.codingplatform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Deterministic tests for natural test sorting, 8-verdict matrix, and ACM penalty scoreboards. */
final class CodingPlatformTest {

  private static final class MutableClock extends Clock {
    private Instant now;

    MutableClock(Instant initial) {
      this.now = initial;
    }

    void advance(Duration d) {
      this.now = this.now.plus(d);
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return now;
    }
  }

  @Test
  void allSixProblemsLoadEightPlusTestsWithNaturalOrdering(@TempDir Path tempDir) {
    JudgeService judge =
        new JudgeService(
            new Database(tempDir.resolve("probs.db")),
            new Sandbox.LocalProcessSandbox(),
            Path.of("samples", "problems"),
            Clock.systemUTC());

    List<JudgeService.TestCasePair> p1 = judge.loadTestCases("p1_sum_two");
    assertEquals(10, p1.size());
    assertEquals("test2.in", p1.get(1).name());
    assertEquals("test10.in", p1.get(9).name());

    for (String id :
        List.of("p2_factorial", "p3_palindrome", "p4_fibonacci", "p5_max_subarray", "p6_gcd")) {
      assertTrue(judge.loadTestCases(id).size() >= 8, "Expected >=8 tests in " + id);
    }
  }

  @Test
  void fullEightVerdictMatrixExecutesDeterministically(@TempDir Path tempDir) {
    JudgeService judge =
        new JudgeService(
            new Database(tempDir.resolve("matrix.db")),
            new Sandbox.LocalProcessSandbox(),
            Path.of("samples", "problems"),
            Clock.systemUTC());
    Path sols = Path.of("samples", "solutions");
    Sandbox.Limits limits = new Sandbox.Limits(Duration.ofMillis(450), 16, 4096);

    assertEquals(Verdict.AC, judge.judge("u", "p1_sum_two", sols.resolve("SumAc.java"), limits).verdict());
    assertEquals(Verdict.WA, judge.judge("u", "p1_sum_two", sols.resolve("SumWa.java"), limits).verdict());
    assertEquals(Verdict.TLE, judge.judge("u", "p1_sum_two", sols.resolve("SumTle.java"), limits).verdict());
    assertEquals(Verdict.MLE, judge.judge("u", "p1_sum_two", sols.resolve("SumMle.java"), limits).verdict());
    assertEquals(Verdict.RE, judge.judge("u", "p1_sum_two", sols.resolve("SumRe.java"), limits).verdict());
    assertEquals(Verdict.CE, judge.judge("u", "p1_sum_two", sols.resolve("SumCe.java"), limits).verdict());
    assertEquals(Verdict.OLE, judge.judge("u", "p1_sum_two", sols.resolve("SumOle.java"), limits).verdict());
    assertEquals(Verdict.IE, judge.judge("u", "missing_prob", sols.resolve("SumAc.java"), limits).verdict());
    assertEquals(Verdict.AC, judge.judge("u", "p2_factorial", sols.resolve("FactorialAc.java"), limits).verdict());
  }

  @Test
  void acmPenaltyScoreboardRanksSolvedAndPenaltyAccurately(@TempDir Path tempDir) {
    MutableClock clock = new MutableClock(Instant.parse("2026-09-01T10:00:00Z"));
    JudgeService judge =
        new JudgeService(
            new Database(tempDir.resolve("acm.db")),
            new Sandbox.LocalProcessSandbox(),
            Path.of("samples", "problems"),
            clock);
    Path sols = Path.of("samples", "solutions");
    Sandbox.Limits limits = new Sandbox.Limits(Duration.ofSeconds(2), 32, 8192);

    // alice: 1 WA + 1 CE (no penalty) -> AC at +10m => 1 solved, 10 + 20 = 30 penalty
    clock.advance(Duration.ofMinutes(2));
    judge.judge("alice", "p1_sum_two", sols.resolve("SumWa.java"), limits);
    clock.advance(Duration.ofMinutes(2));
    judge.judge("alice", "p1_sum_two", sols.resolve("SumCe.java"), limits);
    clock.advance(Duration.ofMinutes(6));
    judge.judge("alice", "p1_sum_two", sols.resolve("SumAc.java"), limits);

    // bob: AC cleanly at +15m => 1 solved, 15 penalty (ranks above alice)
    clock.advance(Duration.ofMinutes(5));
    judge.judge("bob", "p1_sum_two", sols.resolve("SumAc.java"), limits);

    // charlie: 2 solved (even at later times) => ranks #1
    clock.advance(Duration.ofMinutes(10));
    judge.judge("charlie", "p1_sum_two", sols.resolve("SumAc.java"), limits);
    clock.advance(Duration.ofMinutes(5));
    judge.judge("charlie", "p2_factorial", sols.resolve("FactorialAc.java"), limits);

    List<JudgeService.ScoreboardRow> board = judge.computeScoreboard();
    assertEquals(3, board.size());
    assertEquals("charlie", board.get(0).username());
    assertEquals(2, board.get(0).solvedCount());
    assertEquals("bob", board.get(1).username());
    assertEquals(15L, board.get(1).totalPenaltyMinutes());
    assertEquals("alice", board.get(2).username());
    assertEquals(30L, board.get(2).totalPenaltyMinutes());
  }
}
