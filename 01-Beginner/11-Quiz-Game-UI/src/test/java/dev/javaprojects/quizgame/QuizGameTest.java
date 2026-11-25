package dev.javaprojects.quizgame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Random;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class QuizGameTest {
  @Test
  void loaderRejectsMalformedFilesAndLoadsBundledThirtyQuestions() throws IOException {
    List<Question> bundled = QuestionLoader.loadDefaultOrFile(null);
    assertEquals(30, bundled.size());

    assertThrows(
        QuizException.class,
        () -> QuestionLoader.parse("Cat|Prompt|A|B|C|0")); // only 6 fields
    assertThrows(
        QuizException.class,
        () -> QuestionLoader.parse("Cat|Prompt|A|B|C|D|4")); // answer index out of range
    assertThrows(
        QuizException.class,
        () -> QuestionLoader.parse("Cat|Prompt||B|C|D|0")); // empty option
    assertThrows(
        QuizException.class,
        () -> QuestionLoader.parse("# Only comments\n")); // zero questions
  }

  @Test
  void seededShuffleKeepsCorrectAnswerMappedAndScoringWorks() {
    Question q =
        new Question("Java", "What is 2 + 2?", List.of("3", "4", "5", "6"), 1);
    Question shuffledA = q.withShuffledOptions(new Random(77L));
    Question shuffledB = q.withShuffledOptions(new Random(77L));

    assertEquals(shuffledA, shuffledB);
    assertEquals("4", shuffledA.options().get(shuffledA.answerIndex()));

    QuizEngine engine = new QuizEngine(List.of(q));
    engine.startQuiz("Alex", "Java", 1, new Random(77L));
    Question active = engine.currentQuestion();
    QuizEngine.AnswerFeedback fb = engine.submitAnswer(active.answerIndex());
    assertTrue(fb.correct());
    assertEquals(1, engine.score());
    assertEquals(100.0, engine.percentage());
    engine.nextQuestion();
    assertTrue(engine.isFinished());
  }

  @Test
  void highScoreOrderingAndTruncationToTopTen(@TempDir Path dir) throws IOException {
    Path storePath = dir.resolve("highscores.txt");
    HighScoreStore store = new HighScoreStore(storePath);
    Instant base = Instant.parse("2026-01-01T10:00:00Z");

    for (int i = 1; i <= 12; i++) {
      store.recordScore(
          new HighScoreStore.HighScoreEntry(
              "Player" + i, "Java", i, 12, Math.round((i * 1000.0) / 12.0) / 10.0,
              base.plusSeconds(i)));
    }
    List<HighScoreStore.HighScoreEntry> top = store.loadTopTen();
    assertEquals(10, top.size());
    assertEquals("Player12", top.get(0).playerName());
    assertEquals("Player3", top.get(9).playerName());
  }

  @Test
  void uiSmokeTestPlaysThroughCompleteQuiz(@TempDir Path dir) throws Exception {
    Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Requires display");
    List<Question> questions = QuestionLoader.loadDefaultOrFile(null);
    Path scoreFile = dir.resolve("ui-scores.txt");
    Clock clock = Clock.fixed(Instant.parse("2026-05-01T12:00:00Z"), ZoneOffset.UTC);

    SwingUtilities.invokeAndWait(
        () -> {
          MainFrame frame = new MainFrame(questions, scoreFile, new Random(10L), clock);
          frame.startQuiz("Tester", "Java", 3);
          for (int i = 0; i < 3; i++) {
            frame.chooseOption(0);
            frame.clickNext();
          }
          assertTrue(frame.isOnScoreScreen());
          assertTrue(frame.scoreSummaryText().contains("Tester scored"));
          assertEquals(1, frame.highScoreRowCount());
          frame.dispose();
        });
  }
}
