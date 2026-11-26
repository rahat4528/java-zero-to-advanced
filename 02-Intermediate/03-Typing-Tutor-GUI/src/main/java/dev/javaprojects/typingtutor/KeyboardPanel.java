package dev.javaprojects.typingtutor;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.swing.JPanel;

/** On-screen QWERTY keyboard widget highlighting the next expected character key. */
public final class KeyboardPanel extends JPanel {
  private static final long serialVersionUID = 1L;

  private static final List<List<String>> ROWS =
      List.of(
          List.of("`", "1", "2", "3", "4", "5", "6", "7", "8", "9", "0", "-", "="),
          List.of("q", "w", "e", "r", "t", "y", "u", "i", "o", "p", "[", "]", "\\"),
          List.of("a", "s", "d", "f", "g", "h", "j", "k", "l", ";", "'"),
          List.of("z", "x", "c", "v", "b", "n", "m", ",", ".", "/"),
          List.of("SPACE"));

  private static final Map<Character, String> SHIFTED_MAP =
      Map.ofEntries(
          Map.entry('~', "`"),
          Map.entry('!', "1"),
          Map.entry('@', "2"),
          Map.entry('#', "3"),
          Map.entry('$', "4"),
          Map.entry('%', "5"),
          Map.entry('^', "6"),
          Map.entry('&', "7"),
          Map.entry('*', "8"),
          Map.entry('(', "9"),
          Map.entry(')', "0"),
          Map.entry('_', "-"),
          Map.entry('+', "="),
          Map.entry('{', "["),
          Map.entry('}', "]"),
          Map.entry('|', "\\"),
          Map.entry(':', ";"),
          Map.entry('"', "'"),
          Map.entry('<', ","),
          Map.entry('>', "."),
          Map.entry('?', "/"));

  private String highlightedKey = "";

  /** Constructs a fixed-height visual keyboard display panel. */
  public KeyboardPanel() {
    setPreferredSize(new Dimension(680, 210));
    setBackground(new Color(245, 247, 250));
  }

  /** Sets the character whose physical key cap should be highlighted (`null` clears highlight). */
  public void setNextChar(Character ch) {
    if (ch == null) {
      highlightedKey = "";
    } else if (ch == ' ') {
      highlightedKey = "SPACE";
    } else if (SHIFTED_MAP.containsKey(ch)) {
      highlightedKey = SHIFTED_MAP.get(ch);
    } else {
      highlightedKey = String.valueOf(Character.toLowerCase(ch)).toLowerCase(Locale.ROOT);
    }
    repaint();
  }

  /** Returns the currently highlighted key label for testing. */
  public String highlightedKey() {
    return highlightedKey;
  }

  @Override
  protected void paintComponent(Graphics g) {
    super.paintComponent(g);
    Graphics2D g2 = (Graphics2D) g.create();
    try {
      g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      g2.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 13));
      FontMetrics fm = g2.getFontMetrics();

      int panelWidth = getWidth();
      int keyW = 42;
      int keyH = 34;
      int gap = 6;
      int y = 12;

      for (List<String> row : ROWS) {
        int totalW = 0;
        for (String key : row) {
          totalW += "SPACE".equals(key) ? 260 : keyW;
        }
        totalW += gap * Math.max(0, row.size() - 1);
        int x = Math.max(8, (panelWidth - totalW) / 2);

        for (String key : row) {
          int w = "SPACE".equals(key) ? 260 : keyW;
          boolean active = key.equalsIgnoreCase(highlightedKey);
          g2.setColor(active ? new Color(37, 99, 235) : Color.WHITE);
          g2.fillRoundRect(x, y, w, keyH, 8, 8);
          g2.setColor(active ? new Color(29, 78, 216) : new Color(203, 213, 225));
          g2.drawRoundRect(x, y, w, keyH, 8, 8);
          g2.setColor(active ? Color.WHITE : new Color(30, 41, 59));
          String label = "SPACE".equals(key) ? "SPACE" : key.toUpperCase(Locale.ROOT);
          int textX = x + (w - fm.stringWidth(label)) / 2;
          int textY = y + ((keyH - fm.getHeight()) / 2) + fm.getAscent();
          g2.drawString(label, textX, textY);
          x += w + gap;
        }
        y += keyH + gap;
      }
    } finally {
      g2.dispose();
    }
  }
}
