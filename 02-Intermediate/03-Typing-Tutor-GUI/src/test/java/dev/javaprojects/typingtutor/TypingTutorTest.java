package dev.javaprojects.typingtutor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

class TypingTutorTest {
  private static final class MutableClock extends Clock {
    private Instant instant;

    MutableClock(Instant initial) {
      this.instant = initial;
    }

    void advanceSeconds(long seconds) {
      instant = instant.plusSeconds(seconds);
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
      return instant;
    }
  }

  @Test
  void computesWpmAccuracyBackspaceTogglePauseAndStarThresholdsWithFakeClock() {
    Lesson lesson = new Lesson("test-1", "Test", "words", 40, "abcdefghij"); // 10 chars
    MutableClock clock = new MutableClock(Instant.parse("2026-06-01T10:00:00Z"));
    TypingSession session = new TypingSession(lesson, clock, true);

    assertEquals(TypingSession.CharState.CURRENT, session.charStates().get(0));
    assertEquals(100.0, session.accuracy());

    // Type 'a' then wrong 'x', backspace enabled corrects cursor, retype 'b'
    session.typeChar('a');
    session.typeChar('x');
    assertEquals(TypingSession.CharState.WRONG, session.charStates().get(1));
    assertEquals(1, session.errorKeystrokes());
    assertEquals(2, session.totalKeystrokes());
    assertEquals(50.0, session.accuracy(), 0.01);

    session.backspace();
    assertEquals(1, session.cursor());
    session.typeChar('b');
    assertEquals(TypingSession.CharState.CORRECT, session.charStates().get(1));
    assertEquals(3, session.totalKeystrokes());
    assertEquals(1, session.errorKeystrokes()); // total keystrokes vs errors preserved

    // Disabling backspace makes backspace a no-op
    session.setAllowBackspace(false);
    session.backspace();
    assertEquals(2, session.cursor());

    // Pause for 60 seconds so paused time does not lower WPM
    session.pause();
    clock.advanceSeconds(60);
    session.typeChar('z'); // ignored while paused
    assertEquals(2, session.cursor());
    session.resume();

    // Advance 3 seconds total active time for 10 chars -> (10/5) / (3/60) = 40.0 WPM
    clock.advanceSeconds(3);
    for (int i = 2; i < lesson.text().length(); i++) {
      session.typeChar(lesson.text().charAt(i));
    }
    assertEquals(TypingSession.State.COMPLETED, session.state());
    assertEquals(40.0, session.wpm(), 0.1);
    assertEquals(90.9, session.accuracy(), 0.1); // 10/11
    assertEquals(2, session.stars()); // acc < 95%, >= 85% and wpm >= 75% target -> 2 stars

    // Test 3 stars (>=95% acc & >= targetWpm) and 1 star (<85% acc)
    MutableClock fastClock = new MutableClock(Instant.parse("2026-06-01T12:00:00Z"));
    TypingSession threeStar = new TypingSession(lesson, fastClock, true);
    threeStar.typeChar('a');
    fastClock.advanceSeconds(2); // 10 chars in 2s -> 60 WPM
    for (int i = 1; i < lesson.text().length(); i++) {
      threeStar.typeChar(lesson.text().charAt(i));
    }
    assertEquals(3, threeStar.stars());

    TypingSession oneStar = new TypingSession(lesson, fastClock, false);
    for (int i = 0; i < lesson.text().length(); i++) {
      oneStar.typeChar('z'); // all errors
    }
    assertEquals(1, oneStar.stars());
  }

  @Test
  void loadsBundledLessonsRejectsMalformedJsonAndPersistsBestProgressInSqlite()
      throws IOException {
    List<Lesson> bundled = LessonRepository.loadBundled();
    assertEquals(7, bundled.size());

    assertThrows(
        TypingTutorException.class,
        () ->
            LessonRepository.parseAndValidate(
                "{\"id\":\"x\",\"title\":\"Bad\"}", "broken.json"));
    assertThrows(
        TypingTutorException.class,
        () -> LessonRepository.parseAndValidate("{not valid json", "corrupt.json"));

    try (ProgressStore store = ProgressStore.openInMemory()) {
      Instant t1 = Instant.parse("2026-06-01T10:00:00Z");
      ProgressStore.ProgressRecord first =
          store.recordCompletion("alex", "home-row", 32.5, 96.0, 3, t1);
      assertEquals(1, first.attempts());
      assertEquals(32.5, first.bestWpm(), 0.01);

      // Lower second score keeps higher best WPM/stars while incrementing attempts
      ProgressStore.ProgressRecord second =
          store.recordCompletion("alex", "home-row", 20.0, 88.0, 2, t1.plusSeconds(120));
      assertEquals(2, second.attempts());
      assertEquals(32.5, second.bestWpm(), 0.01);
      assertEquals(96.0, second.bestAccuracy(), 0.01);
      assertEquals(3, second.bestStars());

      Optional<ProgressStore.ProgressRecord> loaded = store.find("alex", "home-row");
      assertTrue(loaded.isPresent());
      assertEquals(2, loaded.get().attempts());
    }
  }

  @Test
  void uiSmokeTestCompletesLessonAndUpdatesMetricsOnEdt() throws Exception {
    Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Requires non-headless display");
    List<Lesson> lessons = LessonRepository.loadBundled();
    MutableClock clock = new MutableClock(Instant.parse("2026-06-01T10:00:00Z"));

    try (ProgressStore store = ProgressStore.openInMemory()) {
      SwingUtilities.invokeAndWait(
          () -> {
            TutorFrame frame = new TutorFrame(lessons, store, clock, false);
            String prompt = lessons.get(0).text();
            frame.handleTypedCharacter(prompt.charAt(0));
            clock.advanceSeconds(15);
            for (int i = 1; i < prompt.length(); i++) {
              frame.handleTypedCharacter(prompt.charAt(i));
            }
            assertEquals(TypingSession.State.COMPLETED, frame.activeSession().state());
            assertTrue(frame.metricsText().contains("State: COMPLETED"));
            assertTrue(store.find("learner", lessons.get(0).id()).isPresent());
            frame.dispose();
          });
    }
  }
}
