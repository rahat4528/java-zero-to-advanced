package dev.javaprojects.typingspeed;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Random;
import java.util.Scanner;

/**
 * Console line-mode typing speed test CLI with 3-2-1 countdown, mistakes report, and scores CSV.
 */
public final class Main {
  private static final System.Logger LOGGER = System.getLogger(Main.class.getName());

  private Main() {}

  /**
   * Entry point accepting optional {@code --no-countdown}, {@code --passages}, {@code --scores}.
   */
  public static void main(String[] args) {
    boolean countdown = true;
    Path passagesPath = Path.of("passages.txt");
    Path scoresPath = Path.of("scores.csv");

    for (int i = 0; i < args.length; i++) {
      switch (args[i]) {
        case "--no-countdown" -> countdown = false;
        case "--passages" -> {
          if (i + 1 >= args.length) {
            System.err.println("Missing path after --passages");
            System.exit(1);
            return;
          }
          passagesPath = Path.of(args[++i]);
        }
        case "--scores" -> {
          if (i + 1 >= args.length) {
            System.err.println("Missing path after --scores");
            System.exit(1);
            return;
          }
          scoresPath = Path.of(args[++i]);
        }
        default -> {
          System.err.println("Unknown flag: " + args[i]);
          System.exit(1);
          return;
        }
      }
    }

    PassageRepository repo;
    try {
      repo = PassageRepository.loadDefaultOrFile(passagesPath);
    } catch (IOException | TypingTestException ex) {
      LOGGER.log(System.Logger.Level.ERROR, "Failed to load passages", ex);
      System.err.println("Error loading passages: " + ex.getMessage());
      System.exit(1);
      return;
    }

    ScoreStore scoreStore = new ScoreStore(scoresPath);
    TimeSource clock = System::nanoTime;

    System.out.println("=== Typing Speed Test (Line Mode) ===");
    try {
      Optional<ScoreStore.ScoreEntry> best = scoreStore.bestScore();
      best.ifPresent(
          entry ->
              System.out.printf(
                  Locale.ROOT,
                  "Personal Best: %.2f WPM (%.1f%% accuracy, %s)%n",
                  entry.wpm(),
                  entry.accuracyPercent(),
                  entry.difficulty()));
    } catch (IOException ex) {
      System.out.println("Could not read previous scores: " + ex.getMessage());
    }

    try (Scanner scanner = new Scanner(System.in, StandardCharsets.UTF_8)) {
      System.out.print("Select difficulty (1=EASY, 2=MEDIUM, 3=HARD) [1]: ");
      String choice = scanner.hasNextLine() ? scanner.nextLine().trim() : "1";
      Difficulty difficulty =
          switch (choice) {
            case "2", "MEDIUM", "medium" -> Difficulty.MEDIUM;
            case "3", "HARD", "hard" -> Difficulty.HARD;
            default -> Difficulty.EASY;
          };

      Passage passage = repo.pickRandom(difficulty, new Random());
      System.out.println("\nPassage [" + difficulty + "]:");
      System.out.println(passage.text());
      System.out.println("\nType the passage above and press Enter when finished.");

      if (countdown) {
        runCountdown();
      }
      System.out.print("GO! > ");
      long startNanos = clock.nanoTime();
      String typed = scanner.hasNextLine() ? scanner.nextLine() : "";
      long endNanos = clock.nanoTime();

      TypingMetrics.TypingOutcome outcome =
          TypingMetrics.evaluate(passage.text(), typed, startNanos, endNanos);
      System.out.printf(
          Locale.ROOT,
          "%nTime: %.2f s | WPM: %.2f | Accuracy: %.2f%% (%d/%d chars)%n",
          outcome.elapsedSeconds(),
          outcome.wpm(),
          outcome.accuracy().accuracyPercent(),
          outcome.accuracy().correctChars(),
          outcome.accuracy().typedChars());

      List<TypingMetrics.Mistake> mistakes = outcome.accuracy().mistakes();
      if (mistakes.isEmpty()) {
        System.out.println("Mistakes: None (100% exact match!)");
      } else {
        System.out.println("Mistakes (" + mistakes.size() + "):");
        int limit = Math.min(15, mistakes.size());
        for (int i = 0; i < limit; i++) {
          System.out.println("  - " + mistakes.get(i).format());
        }
        if (mistakes.size() > limit) {
          System.out.println("  ... and " + (mistakes.size() - limit) + " more.");
        }
      }

      try {
        scoreStore.append(
            new ScoreStore.ScoreEntry(
                Instant.now(),
                difficulty,
                outcome.wpm(),
                outcome.accuracy().accuracyPercent(),
                outcome.elapsedSeconds()));
        scoreStore
            .bestScore()
            .ifPresent(
                b ->
                    System.out.printf(
                        Locale.ROOT,
                        "Best Score on Record: %.2f WPM (%.1f%%)%n",
                        b.wpm(),
                        b.accuracyPercent()));
      } catch (IOException ex) {
        System.err.println("Could not save score: " + ex.getMessage());
      }
    }
  }

  private static void runCountdown() {
    for (int i = 3; i >= 1; i--) {
      System.out.println(i + "...");
      try {
        Thread.sleep(500L);
      } catch (InterruptedException ex) {
        Thread.currentThread().interrupt();
        break;
      }
    }
  }
}
