package dev.javaprojects.quizgame;

import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Random;
import javax.swing.SwingUtilities;

/** Entry point for the Swing Quiz Game application. */
public final class Main {
  private static final System.Logger LOGGER = System.getLogger(Main.class.getName());

  private Main() {}

  /**
   * Loads {@code questions.txt} and launches the Swing quiz window (or checks {@code --validate}).
   */
  public static void main(String[] args) {
    Path questionsFile = Path.of("questions.txt");
    final Path highScoresFile = Path.of("highscores.txt");
    List<Question> questions;
    try {
      questions = QuestionLoader.loadDefaultOrFile(questionsFile);
    } catch (IOException | QuizException ex) {
      LOGGER.log(System.Logger.Level.ERROR, "Unable to load quiz questions", ex);
      System.err.println("Question bank error: " + ex.getMessage());
      System.exit(1);
      return;
    }

    if (args.length > 0 && "--validate".equals(args[0])) {
      System.out.println("Loaded and validated " + questions.size() + " questions.");
      return;
    }

    if (GraphicsEnvironment.isHeadless()) {
      System.err.println("Headless environment detected. Use --validate to check questions.");
      System.exit(1);
      return;
    }

    SwingUtilities.invokeLater(
        () -> {
          MainFrame frame =
              new MainFrame(questions, highScoresFile, new Random(), Clock.systemUTC());
          frame.setVisible(true);
        });
  }
}
