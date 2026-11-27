package dev.javaprojects.codeeditor;

import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Rectangle;
import java.io.Serial;
import javax.swing.JComponent;
import javax.swing.JTextPane;
import javax.swing.text.Element;

/** Lightweight row-header gutter rendering 1-based line numbers aligned to wrapped text lines. */
public final class LineNumberGutter extends JComponent {
  @Serial private static final long serialVersionUID = 1L;

  private final JTextPane editorPane;
  private transient ThemePalette theme;

  /** Constructs a line gutter paired with {@code editorPane}. */
  public LineNumberGutter(JTextPane editorPane, ThemePalette theme) {
    this.editorPane = editorPane;
    this.theme = theme;
    setFont(editorPane.getFont());
    updatePreferredWidth();
  }

  /** Rebuilds width and repaints after font zoom or theme switch cleanly. */
  public void updateThemeAndFont(ThemePalette nextTheme, Font nextFont) {
    this.theme = nextTheme;
    setFont(nextFont);
    updatePreferredWidth();
    repaint();
  }

  /** Recalculates gutter column width for the current total line count. */
  public void updatePreferredWidth() {
    int lineCount = Math.max(1, editorPane.getDocument().getDefaultRootElement().getElementCount());
    int digits = Math.max(3, Integer.toString(lineCount).length() + 1);
    FontMetrics fm = getFontMetrics(getFont());
    int width = Math.max(38, digits * fm.charWidth('0') + 14);
    Dimension pref = new Dimension(width, Integer.MAX_VALUE / 2);
    if (getPreferredSize().width != width) {
      setPreferredSize(pref);
      revalidate();
    }
  }

  @Override
  protected void paintComponent(Graphics graphics) {
    Rectangle clip = graphics.getClipBounds();
    graphics.setColor(theme.gutterBg());
    graphics.fillRect(clip.x, clip.y, clip.width, clip.height);

    graphics.setColor(theme.gutterFg());
    graphics.setFont(getFont());
    FontMetrics fm = graphics.getFontMetrics();
    Element root = editorPane.getDocument().getDefaultRootElement();
    int totalLines = root.getElementCount();

    for (int idx = 0; idx < totalLines; idx++) {
      Element lineElem = root.getElement(idx);
      try {
        Rectangle r = editorPane.modelToView2D(lineElem.getStartOffset()).getBounds();
        if (r.y + r.height < clip.y) {
          continue;
        }
        if (r.y > clip.y + clip.height) {
          break;
        }
        String label = Integer.toString(idx + 1);
        int textX = getWidth() - fm.stringWidth(label) - 8;
        int baseline = r.y + fm.getAscent();
        graphics.drawString(label, Math.max(4, textX), baseline);
      } catch (Exception ignored) {
        // Ignore transient geometry mismatches during active document mutation.
      }
    }
  }
}
