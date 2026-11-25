package dev.javaprojects.stopwatch;

import java.awt.GraphicsEnvironment;
import javax.swing.SwingUtilities;

/** Entry point for the Swing Stopwatch & Countdown Timer GUI. */
public final class Main {
  private Main() {}

  /**
   * Launches the Swing frame or outputs a formatting snapshot with {@code --snapshot}.
   */
  public static void main(String[] args) {
    if (args.length > 0 && "--snapshot".equals(args[0])) {
      System.out.println(
          "Stopwatch 1234ms -> " + StopwatchModel.formatCentiseconds(1_234_000_000L));
      return;
    }
    if (GraphicsEnvironment.isHeadless()) {
      System.err.println("Headless environment detected. Use --snapshot for CLI verification.");
      System.exit(1);
      return;
    }
    SwingUtilities.invokeLater(
        () -> {
          StopwatchFrame frame = new StopwatchFrame();
          frame.startUiTimer();
          frame.setVisible(true);
        });
  }
}
