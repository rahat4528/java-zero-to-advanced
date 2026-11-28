package dev.javaprojects.budgettracker;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.io.Serial;
import java.util.List;
import javax.swing.JPanel;

/**
 * Custom Java2D dashboard canvas rendering Category Expense Pie, Monthly Income vs Expense Bars,
 * and Running Balance Line cleanly without external charting library dependencies.
 */
public final class DashboardChartsPanel extends JPanel {
  @Serial private static final long serialVersionUID = 1L;

  private static final Color[] PALETTE = {
    new Color(37, 99, 235),
    new Color(220, 38, 38),
    new Color(16, 185, 129),
    new Color(245, 158, 11),
    new Color(139, 92, 246)
  };

  private transient List<ReportService.PieSlice> pieSlices = List.of();
  private transient List<ReportService.MonthlyBar> monthlyBars = List.of();
  private transient List<ReportService.BalancePoint> balanceLine = List.of();

  /** Creates a responsive chart panel ready for live dashboard updates. */
  public DashboardChartsPanel() {
    setPreferredSize(new Dimension(960, 260));
    setBackground(Color.WHITE);
  }

  /** Replaces displayed chart datasets cleanly on the EDT. */
  public void updateSeries(
      List<ReportService.PieSlice> pie,
      List<ReportService.MonthlyBar> bars,
      List<ReportService.BalancePoint> line) {
    this.pieSlices = pie == null ? List.of() : List.copyOf(pie);
    this.monthlyBars = bars == null ? List.of() : List.copyOf(bars);
    this.balanceLine = line == null ? List.of() : List.copyOf(line);
    repaint();
  }

  @Override
  protected void paintComponent(Graphics graphics) {
    super.paintComponent(graphics);
    Graphics2D g2 = (Graphics2D) graphics.create();
    try {
      g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      int w = getWidth();
      int h = getHeight();
      int colW = Math.max(120, w / 3);
      drawPie(g2, 12, 28, colW - 24, h - 40);
      drawBars(g2, colW + 12, 28, colW - 24, h - 40);
      drawLine(g2, (colW * 2) + 12, 28, w - (colW * 2) - 24, h - 40);
    } finally {
      g2.dispose();
    }
  }

  private void drawPie(Graphics2D g2, int x, int y, int w, int h) {
    g2.setColor(Color.DARK_GRAY);
    g2.setFont(g2.getFont().deriveFont(Font.BOLD, 12f));
    g2.drawString("Expense by Category", x, y - 8);
    long total = pieSlices.stream().mapToLong(ReportService.PieSlice::expenseCents).sum();
    if (total <= 0) {
      g2.drawString("No expenses", x + 10, y + 30);
      return;
    }
    int dia = Math.max(40, Math.min(w - 110, h - 10));
    int startAngle = 0;
    for (int idx = 0; idx < pieSlices.size(); idx++) {
      ReportService.PieSlice slice = pieSlices.get(idx);
      int arc =
          idx == pieSlices.size() - 1
              ? 360 - startAngle
              : (int) Math.round((slice.expenseCents() * 360.0) / total);
      g2.setColor(PALETTE[idx % PALETTE.length]);
      g2.fillArc(x, y + 4, dia, dia, startAngle, arc);
      g2.drawString(slice.categoryName(), x + dia + 10, y + 20 + (idx * 16));
      startAngle += arc;
    }
  }

  private void drawBars(Graphics2D g2, int x, int y, int w, int h) {
    g2.setColor(Color.DARK_GRAY);
    g2.drawString("Monthly Income vs Expense", x, y - 8);
    if (monthlyBars.isEmpty()) {
      g2.drawString("No monthly data", x + 10, y + 30);
      return;
    }
    long maxVal = 1L;
    for (ReportService.MonthlyBar b : monthlyBars) {
      maxVal = Math.max(maxVal, Math.max(b.incomeCents(), b.expenseCents()));
    }
    int groupW = Math.max(24, w / monthlyBars.size());
    int barW = Math.max(6, (groupW - 10) / 2);
    int chartH = Math.max(20, h - 22);
    for (int idx = 0; idx < monthlyBars.size(); idx++) {
      ReportService.MonthlyBar bar = monthlyBars.get(idx);
      int gx = x + (idx * groupW);
      int incH = (int) Math.round((bar.incomeCents() * (double) chartH) / maxVal);
      int expH = (int) Math.round((bar.expenseCents() * (double) chartH) / maxVal);
      g2.setColor(new Color(16, 185, 129));
      g2.fillRect(gx, y + chartH - incH, barW, incH);
      g2.setColor(new Color(220, 38, 38));
      g2.fillRect(gx + barW + 2, y + chartH - expH, barW, expH);
      g2.setColor(Color.DARK_GRAY);
      g2.drawString(bar.month().toString().substring(2), gx, y + chartH + 14);
    }
  }

  private void drawLine(Graphics2D g2, int x, int y, int w, int h) {
    g2.setColor(Color.DARK_GRAY);
    g2.drawString("Cumulative Balance", x, y - 8);
    if (balanceLine.size() < 2) {
      g2.drawString(
          balanceLine.isEmpty()
              ? "No points"
              : new Money(balanceLine.get(0).netBalanceCents()).format(),
          x + 10,
          y + 30);
      return;
    }
    long minBal = Long.MAX_VALUE;
    long maxBal = Long.MIN_VALUE;
    for (ReportService.BalancePoint pt : balanceLine) {
      minBal = Math.min(minBal, pt.netBalanceCents());
      maxBal = Math.max(maxBal, pt.netBalanceCents());
    }
    long span = Math.max(1L, maxBal - minBal);
    g2.setColor(new Color(37, 99, 235));
    int count = balanceLine.size();
    for (int idx = 1; idx < count; idx++) {
      int x1 = x + ((idx - 1) * (w - 10)) / (count - 1);
      int x2 = x + (idx * (w - 10)) / (count - 1);
      int y1 = y + h - 10 - (int) (((balanceLine.get(idx - 1).netBalanceCents() - minBal) * (h - 20)) / span);
      int y2 = y + h - 10 - (int) (((balanceLine.get(idx).netBalanceCents() - minBal) * (h - 20)) / span);
      g2.drawLine(x1, y1, x2, y2);
    }
  }
}
