package dev.javaprojects.imagefilter;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.awt.Image;
import java.awt.image.BufferedImage;
import javax.swing.BorderFactory;
import javax.swing.ImageIcon;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;

/** Optional side-by-side Swing preview window displaying original and filtered rasters. */
public final class PreviewFrame extends JFrame {
  private static final long serialVersionUID = 1L;

  /** Constructs a non-blocking preview frame scaled neatly to fit desktop viewports. */
  public PreviewFrame(Raster original, Raster filtered, String pipelineLabel, long elapsedMs) {
    super("Image Filter Preview - " + pipelineLabel);
    setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
    setLayout(new BorderLayout(8, 8));

    JLabel header =
        new JLabel(
            "Pipeline: "
                + pipelineLabel
                + " | Output: "
                + filtered.width()
                + "x"
                + filtered.height()
                + " | Elapsed: "
                + elapsedMs
                + " ms",
            SwingConstants.CENTER);
    header.setBorder(BorderFactory.createEmptyBorder(8, 8, 4, 8));
    add(header, BorderLayout.NORTH);

    JPanel grid = new JPanel(new GridLayout(1, 2, 10, 10));
    grid.setBorder(BorderFactory.createEmptyBorder(8, 10, 10, 10));
    grid.add(makePanel("Original", original.toArgbBufferedImage()));
    grid.add(makePanel("Filtered", filtered.toArgbBufferedImage()));
    add(grid, BorderLayout.CENTER);

    pack();
    setLocationRelativeTo(null);
  }

  private static JPanel makePanel(String title, BufferedImage image) {
    JPanel panel = new JPanel(new BorderLayout(4, 4));
    panel.add(new JLabel(title, SwingConstants.CENTER), BorderLayout.NORTH);
    int maxDim = 420;
    int w = image.getWidth();
    int h = image.getHeight();
    double scale = Math.min(1.0, Math.min((double) maxDim / w, (double) maxDim / h));
    Image scaled =
        image.getScaledInstance(
            Math.max(1, (int) Math.round(w * scale)),
            Math.max(1, (int) Math.round(h * scale)),
            Image.SCALE_SMOOTH);
    JLabel view = new JLabel(new ImageIcon(scaled), SwingConstants.CENTER);
    view.setPreferredSize(new Dimension(440, 440));
    panel.add(view, BorderLayout.CENTER);
    return panel;
  }
}
