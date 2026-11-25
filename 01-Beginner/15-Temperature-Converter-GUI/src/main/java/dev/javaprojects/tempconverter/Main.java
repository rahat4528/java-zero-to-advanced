package dev.javaprojects.tempconverter;

import java.awt.GraphicsEnvironment;
import javax.swing.SwingUtilities;

/** Entry point for the Swing Temperature Converter GUI. */
public final class Main {
  private Main() {}

  /** Launches the Swing frame or validates conversion snapshot with {@code --snapshot}. */
  public static void main(String[] args) {
    if (args.length > 0 && "--snapshot".equals(args[0])) {
      System.out.println(TemperatureConverter.convertFrom(
          TemperatureConverter.Scale.CELSIUS, 37.0).formatSummary(2));
      return;
    }
    if (GraphicsEnvironment.isHeadless()) {
      System.err.println("Headless environment detected. Use --snapshot for CLI output.");
      System.exit(1);
      return;
    }
    SwingUtilities.invokeLater(() -> new ConverterFrame().setVisible(true));
  }
}
