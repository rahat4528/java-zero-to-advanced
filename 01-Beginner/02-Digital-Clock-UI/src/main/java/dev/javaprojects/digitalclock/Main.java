package dev.javaprojects.digitalclock;

import java.awt.GraphicsEnvironment;
import java.nio.file.Path;
import java.time.Clock;
import javax.swing.SwingUtilities;

/** Entry point for the Digital Clock Swing UI application. */
public final class Main {
  private Main() {}

  /**
   * Launches the Swing clock frame or prints a formatted sample snapshot with {@code --snapshot}.
   */
  public static void main(String[] args) {
    Clock clock = Clock.systemDefaultZone();
    Path settingsPath = Path.of("clock-settings.properties");
    if (args.length > 0 && "--snapshot".equals(args[0])) {
      ClockOptions opts = new Settings(settingsPath).load();
      System.out.println(ClockFormatter.formatSummary(clock.instant(), opts, clock.getZone()));
      return;
    }
    if (GraphicsEnvironment.isHeadless()) {
      System.err.println(
          "Headless display environment detected. Use --snapshot for non-GUI output.");
      System.exit(1);
    }
    SwingUtilities.invokeLater(
        () -> {
          ClockFrame frame = new ClockFrame(clock, settingsPath);
          frame.startClock();
          frame.setVisible(true);
        });
  }
}
