package dev.javaprojects.typingtutor;

import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Locale;
import javax.swing.SwingUtilities;

/** Entry point for {@code 03-Typing-Tutor-GUI}. */
public final class Main {
  private static final System.Logger LOGGER = System.getLogger(Main.class.getName());

  private Main() {}

  /** Launches the Typing Tutor GUI or runs a CLI {@code --snapshot} validation check. */
  public static void main(String[] args) {
    boolean snapshot = false;
    Path lessonsDir = null;
    Path dbPath = Path.of("typing_tutor.db");

    for (int i = 0; i < args.length; i++) {
      switch (args[i]) {
        case "--snapshot" -> snapshot = true;
        case "--lessons" -> {
          if (i + 1 >= args.length) {
            System.err.println("Missing folder path after --lessons");
            System.exit(1);
            return;
          }
          lessonsDir = Path.of(args[++i]);
        }
        case "--db" -> {
          if (i + 1 >= args.length) {
            System.err.println("Missing database path after --db");
            System.exit(1);
            return;
          }
          dbPath = Path.of(args[++i]);
        }
        default -> {
          System.err.println("Unknown option: " + args[i]);
          System.exit(1);
          return;
        }
      }
    }

    final List<Lesson> loaded;
    try {
      loaded =
          lessonsDir == null
              ? LessonRepository.loadBundled()
              : LessonRepository.loadFromDirectory(lessonsDir);
    } catch (IOException | TypingTutorException ex) {
      LOGGER.log(System.Logger.Level.ERROR, "Failed to load lessons", ex);
      System.err.println("Lesson error: " + ex.getMessage());
      System.exit(1);
      return;
    }

    if (snapshot) {
      Lesson sample = loaded.get(0);
      TypingSession session = new TypingSession(sample, Clock.systemUTC(), true);
      System.out.printf(
          Locale.ROOT,
          "Loaded %d lessons. Sample [%s]: \"%s\" (target %d WPM, initial accuracy %.1f%%)%n",
          loaded.size(),
          sample.id(),
          sample.title(),
          sample.targetWpm(),
          session.accuracy());
      return;
    }

    if (GraphicsEnvironment.isHeadless()) {
      System.err.println("Headless environment detected. Use --snapshot for CLI validation.");
      System.exit(1);
      return;
    }

    final ProgressStore store = ProgressStore.openFile(dbPath);
    SwingUtilities.invokeLater(
        () -> {
          TutorFrame frame = new TutorFrame(loaded, store, Clock.systemUTC());
          frame.startUiTimer();
          frame.setVisible(true);
        });
  }
}
