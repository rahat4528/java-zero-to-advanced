package dev.javaprojects.quiztimer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.GraphicsEnvironment;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class QuizTimerTest {
  private static final class TestClock extends Clock {
    private Instant now;

    TestClock(Instant initial) {
      this.now = initial;
    }

    void advanceSeconds(long seconds) {
      this.now = this.now.plusSeconds(seconds);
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

  private static List<Question> samplePool() {
    List<Question> list = new ArrayList<>();
    for (int index = 1; index <= 6; index++) {
      list.add(
          new Question(
              "sample-" + index,
              index <= 4 ? "Java" : "Databases",
              index % 2 == 0 ? "MEDIUM" : "EASY",
              "Sample Question " + index + "?",
              List.of("Opt0-" + index, "Opt1-" + index, "Opt2-" + index, "Opt3-" + index),
              index % 4));
    }
    return list;
  }

  @Test
  void scoringTableMatchesBaseTimeAndStreakBonuses() {
    assertEquals(0, ScoreCalculator.scoreForAnswer(false, 25, 0));
    assertEquals(15, ScoreCalculator.scoreForAnswer(true, 5, 1));
    assertEquals(15, ScoreCalculator.scoreForAnswer(true, 5, 2));
    assertEquals(17, ScoreCalculator.scoreForAnswer(true, 5, 3));
    assertEquals(19, ScoreCalculator.scoreForAnswer(true, 5, 4));
    assertEquals(21, ScoreCalculator.scoreForAnswer(true, 5, 5));
    assertEquals(10, ScoreCalculator.scoreForAnswer(true, -3, 1));
  }

  @Test
  void timeoutCountsAsWrongResetsStreakAndAutoAdvances() {
    TestClock clock = new TestClock(Instant.parse("2026-11-26T10:00:00Z"));
    QuizSession session =
        new QuizSession(samplePool(), "Java", "ALL", 4, 20, null, clock, new Random(7L));

    QuizSession.AnswerOutcome q1 = session.submitAnswer(session.currentQuestion().correctIndex());
    assertEquals(30, q1.pointsEarned());
    assertEquals(1, q1.currentStreak());

    QuizSession.AnswerOutcome q2 = session.submitAnswer(session.currentQuestion().correctIndex());
    assertEquals(2, q2.currentStreak());

    clock.advanceSeconds(20);
    assertTrue(session.tick());
    assertEquals(0, session.currentStreak());
    assertEquals(4, session.currentQuestionNumber());
    assertEquals(3, session.reviewEntries().size());
    assertTrue(session.reviewEntries().get(2).timedOut());
    assertFalse(session.reviewEntries().get(2).correct());
    assertNull(session.reviewEntries().get(2).selectedIndex());
    assertEquals(0, session.reviewEntries().get(2).pointsEarned());

    clock.advanceSeconds(25);
    assertTrue(session.tick());
    assertTrue(session.isFinished());
    assertEquals(4, session.reviewEntries().size());
  }

  @Test
  void streakResetsOnWrongAnswerAndRebuildsOnSubsequentCorrectAnswers() {
    TestClock clock = new TestClock(Instant.parse("2026-11-26T10:00:00Z"));
    QuizSession session =
        new QuizSession(samplePool(), "All", "ALL", 6, 15, null, clock, new Random(11L));

    for (int step = 0; step < 3; step++) {
      QuizSession.AnswerOutcome outcome =
          session.submitAnswer(session.currentQuestion().correctIndex());
      assertEquals(step + 1, outcome.currentStreak());
    }
    assertEquals(27, session.reviewEntries().get(2).pointsEarned());

    int wrongOption = (session.currentQuestion().correctIndex() + 1) % 4;
    QuizSession.AnswerOutcome wrong = session.submitAnswer(wrongOption);
    assertFalse(wrong.correct());
    assertEquals(0, wrong.currentStreak());
    assertEquals(0, wrong.pointsEarned());

    QuizSession.AnswerOutcome recovered =
        session.submitAnswer(session.currentQuestion().correctIndex());
    assertEquals(1, recovered.currentStreak());
    assertEquals(25, recovered.pointsEarned());
    assertEquals(3, session.maxStreak());
  }

  @Test
  void fiftyFiftyEliminatesExactlyTwoWrongOptionsAndNeverTheCorrectOne() {
    TestClock clock = new TestClock(Instant.parse("2026-11-26T10:00:00Z"));
    for (long seed = 1L; seed <= 25L; seed++) {
      QuizSession session =
          new QuizSession(samplePool(), "All", "ALL", 3, 20, null, clock, new Random(seed));
      int correct = session.currentQuestion().correctIndex();
      Set<Integer> removed = session.useFiftyFifty();
      assertEquals(2, removed.size());
      assertFalse(removed.contains(correct));
      assertThrows(QuizException.class, session::useFiftyFifty);
      int firstEliminated = removed.iterator().next();
      assertThrows(QuizException.class, () -> session.submitAnswer(firstEliminated));
    }
  }

  @Test
  void extraTenSecondsLifelineAddsTenSecondsOnce() {
    TestClock clock = new TestClock(Instant.parse("2026-11-26T10:00:00Z"));
    QuizSession session =
        new QuizSession(samplePool(), "All", "ALL", 2, 10, null, clock, new Random(9L));

    clock.advanceSeconds(6);
    assertEquals(4, session.remainingQuestionSeconds());
    session.useExtraTenSeconds();
    assertEquals(14, session.remainingQuestionSeconds());
    assertThrows(QuizException.class, session::useExtraTenSeconds);
  }

  @Test
  void seededShuffleIsDeterministicAndTracksCorrectOptionMapping() {
    TestClock clock = new TestClock(Instant.parse("2026-11-26T10:00:00Z"));
    QuizSession first =
        new QuizSession(samplePool(), "All", "ALL", 5, 20, null, clock, new Random(99L));
    QuizSession second =
        new QuizSession(samplePool(), "All", "ALL", 5, 20, null, clock, new Random(99L));

    assertEquals(first.questions(), second.questions());
    for (QuizSession.ShuffledQuestion item : first.questions()) {
      String expectedCorrectText = item.source().options().get(item.source().correctIndex());
      assertEquals(expectedCorrectText, item.options().get(item.correctIndex()));
    }

    QuizSession different =
        new QuizSession(samplePool(), "All", "ALL", 5, 20, null, clock, new Random(100L));
    assertNotEquals(first.questions(), different.questions());
  }

  @Test
  void overallTimeLimitExpiryMarksRemainingQuestionsTimedOutAndFinishes() {
    TestClock clock = new TestClock(Instant.parse("2026-11-26T10:00:00Z"));
    QuizSession session =
        new QuizSession(samplePool(), "All", "ALL", 4, 30, 25, clock, new Random(3L));

    assertEquals(25, session.remainingOverallSeconds());
    clock.advanceSeconds(5);
    session.submitAnswer(session.currentQuestion().correctIndex());

    clock.advanceSeconds(20);
    assertTrue(session.isOverallExpired());
    assertTrue(session.tick());
    assertTrue(session.isFinished());
    assertTrue(session.isEndedByOverallLimit());
    assertEquals(4, session.reviewEntries().size());
    assertTrue(session.reviewEntries().get(1).timedOut());
    assertTrue(session.reviewEntries().get(3).timedOut());
    assertEquals(1, session.correctCount());
  }

  @Test
  void bundledFortyQuestionsHistoryStoreAndReviewDataRoundTrip(@TempDir Path tempDir) {
    List<Question> bundled = QuestionRepository.loadBundled();
    assertEquals(40, bundled.size());
    assertEquals(10, QuestionRepository.filter(bundled, "Java", "ALL").size());
    assertThrows(QuizException.class, () -> QuestionRepository.parseJson("{not-array}"));

    TestClock clock = new TestClock(Instant.parse("2026-11-26T12:30:00Z"));
    QuizSession session =
        new QuizSession(bundled, "Algorithms", "ALL", 3, 25, 180, clock, new Random(15L));
    session.submitAnswer(session.currentQuestion().correctIndex());
    int wrong = (session.currentQuestion().correctIndex() + 1) % 4;
    session.submitAnswer(wrong);
    clock.advanceSeconds(30);
    session.tick();
    assertTrue(session.isFinished());

    List<QuizSession.ReviewEntry> reviews = session.reviewEntries();
    assertEquals(3, reviews.size());
    assertTrue(reviews.get(0).correct());
    assertEquals(wrong, reviews.get(1).selectedIndex());
    assertFalse(reviews.get(1).correct());
    assertTrue(reviews.get(2).timedOut());

    HistoryStore store = new HistoryStore(tempDir.resolve("quiz.db"), clock);
    assertEquals(1, store.schemaVersion());
    HistoryStore.QuizAttempt saved = store.recordSession(session);
    List<HistoryStore.QuizAttempt> loaded = store.listRecent(10);
    assertEquals(1, loaded.size());
    assertEquals(saved.totalScore(), loaded.get(0).totalScore());
    assertEquals("Algorithms", loaded.get(0).category());
    assertEquals(1, loaded.get(0).correctCount());
  }

  @Test
  void swingFrameStartsQuizAndDisposesOnEdt(@TempDir Path tempDir) throws Exception {
    Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Requires non-headless display");
    List<Question> bundled = QuestionRepository.loadBundled();
    TestClock clock = new TestClock(Instant.parse("2026-11-26T14:00:00Z"));
    HistoryStore store = new HistoryStore(tempDir.resolve("ui.db"), clock);
    AtomicReference<QuizFrame> ref = new AtomicReference<>();
    SwingUtilities.invokeAndWait(
        () -> {
          QuizFrame frame = new QuizFrame(bundled, store, clock, new Random(1L));
          ref.set(frame);
          assertEquals("setup", frame.currentCardName());
          frame.startQuizFromSetup();
          assertEquals("play", frame.currentCardName());
          assertTrue(frame.currentQuestionText().contains("Question 1"));
          frame.dispose();
        });
    assertFalse(ref.get().isDisplayable());
  }
}
