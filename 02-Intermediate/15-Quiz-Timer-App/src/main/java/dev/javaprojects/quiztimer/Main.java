package dev.javaprojects.quiztimer;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import javax.swing.SwingUtilities;

/** CLI and Swing application entry point for Quiz Timer App. */
public final class Main {
  private Main() {}

  /** Launches the Swing UI, runs {@code --snapshot} demo verification, or prints usage. */
  public static void main(String[] args) {
    try {
      run(args);
    } catch (QuizException ex) {
      System.err.println("Error: " + ex.getMessage());
      System.exit(2);
    }
  }

  static void run(String[] args) {
    Path dbPath = Path.of(System.getProperty("user.home"), ".quiz-timer-app", "history.db");
    boolean snapshot = false;
    for (int index = 0; index < args.length; index++) {
      String arg = args[index];
      switch (arg) {
        case "--help", "-h" -> {
          printUsage();
          return;
        }
        case "--snapshot" -> snapshot = true;
        case "--db" -> {
          if (index + 1 >= args.length) {
            throw new QuizException("Missing path after --db");
          }
          dbPath = Path.of(args[++index]);
        }
        default -> throw new QuizException("Unknown option: " + arg);
      }
    }

    final List<Question> questions = QuestionRepository.loadBundled();
    if (snapshot) {
      runSnapshot(questions, dbPath, args.length > 0 && containsFlag(args, "--db"));
      return;
    }

    final HistoryStore store = new HistoryStore(dbPath, Clock.systemUTC());
    SwingUtilities.invokeLater(
        () -> {
          QuizFrame frame = new QuizFrame(questions, store, Clock.systemUTC(), new Random());
          frame.setVisible(true);
        });
  }

  private static boolean containsFlag(String[] args, String flag) {
    for (String arg : args) {
      if (flag.equals(arg)) {
        return true;
      }
    }
    return false;
  }

  private static void runSnapshot(List<Question> questions, Path customDbPath, boolean keepCustom) {
    Path tempDir = null;
    try {
      Path targetDb = customDbPath;
      if (!keepCustom) {
        tempDir = Files.createTempDirectory("quiz-timer-snap-");
        targetDb = tempDir.resolve("history.db");
      }
      MutableClock demoClock = new MutableClock(Instant.parse("2026-11-26T00:00:00Z"));
      QuizSession session =
          new QuizSession(
              questions, "Java", "ALL", 4, 20, 120, demoClock, new Random(42L));

      session.useFiftyFifty();
      int eliminatedCount = session.eliminatedOptions().size();
      int correctZero = session.currentQuestion().correctIndex();
      final QuizSession.AnswerOutcome out1 = session.submitAnswer(correctZero);

      session.useExtraTenSeconds();
      int budgetAfterExtra = session.currentQuestionBudgetSeconds();
      demoClock.advance(Duration.ofSeconds(budgetAfterExtra));
      boolean q2TimedOut = session.tick();

      final QuizSession.AnswerOutcome out3 =
          session.submitAnswer(session.currentQuestion().correctIndex());
      final QuizSession.AnswerOutcome out4 =
          session.submitAnswer(session.currentQuestion().correctIndex());

      HistoryStore store = new HistoryStore(targetDb, demoClock);
      HistoryStore.QuizAttempt saved = store.recordSession(session);
      List<HistoryStore.QuizAttempt> recent = store.listRecent(10);

      System.out.printf(
          Locale.ROOT,
          "BundledQuestions=%d SessionQuestions=%d Eliminated5050=%d BudgetAfterExtra=%ds%n",
          questions.size(),
          session.questionCount(),
          eliminatedCount,
          budgetAfterExtra);
      System.out.printf(
          Locale.ROOT,
          "Q1=%dpts Q2TimedOut=%s Q3=%dpts Q4=%dpts FinalScore=%d Correct=%d/%d ReviewRows=%d%n",
          out1.pointsEarned(),
          q2TimedOut,
          out3.pointsEarned(),
          out4.pointsEarned(),
          session.totalScore(),
          session.correctCount(),
          session.questionCount(),
          session.reviewEntries().size());
      System.out.printf(
          Locale.ROOT,
          "SQLiteSavedId=%d RecentHistoryCount=%d%n",
          saved.id(),
          recent.size());
    } catch (Exception ex) {
      throw new QuizException("Snapshot execution failed: " + ex.getMessage(), ex);
    } finally {
      if (tempDir != null) {
        deleteDirectoryQuietly(tempDir);
      }
    }
  }

  private static void deleteDirectoryQuietly(Path dir) {
    try (var walk = Files.walk(dir)) {
      List<Path> paths = walk.sorted((left, right) -> right.compareTo(left)).toList();
      for (Path path : paths) {
        Files.deleteIfExists(path);
      }
    } catch (Exception ignored) {
      // Best-effort cleanup of snapshot temp directory.
    }
  }

  private static void printUsage() {
    System.out.println(
        """
        Usage: java -jar quiz-timer-app.jar [options]
          --snapshot      Run deterministic quiz & SQLite history verification demo
          --db <path>     Custom SQLite database file for quiz history
          -h, --help      Print this help text
        """);
  }

  /** Minimal mutable UTC clock used for deterministic {@code --snapshot} execution. */
  private static final class MutableClock extends Clock {
    private Instant now;

    private MutableClock(Instant initial) {
      this.now = initial;
    }

    void advance(Duration delta) {
      this.now = this.now.plus(delta);
    }

    @Override
    public ZoneOffset getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(java.time.ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return now;
    }
  }
}
