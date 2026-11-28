package dev.javaprojects.budgettracker;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.io.Serial;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Objects;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.table.DefaultTableModel;

/** Swing desktop dashboard uniting ledger tables, budget alerts, and Java2D analytics charts. */
public final class BudgetFrame extends JFrame {
  @Serial private static final long serialVersionUID = 1L;

  private final transient Database db;
  private final transient TransactionService txService;
  private final transient BudgetService budgetService;
  private final transient ReportService reportService;
  private final transient Clock clock;

  private final DefaultTableModel txTableModel =
      new DefaultTableModel(
          new Object[] {"ID", "Date", "Account", "Category", "Amount", "Payee", "Tags"}, 0) {
        @Serial private static final long serialVersionUID = 1L;

        @Override
        public boolean isCellEditable(int row, int column) {
          return false;
        }
      };
  private final JPanel budgetBarsPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 8));
  private final DashboardChartsPanel chartsPanel = new DashboardChartsPanel();
  private final JLabel balanceHeader = new JLabel("Net Balance: $0.00");

  /** Constructs the Budget Tracker desktop window and triggers startup recurring check. */
  public BudgetFrame(
      Database db,
      TransactionService txService,
      BudgetService budgetService,
      RecurringService recurringService,
      ReportService reportService,
      Clock clock) {
    super("Budget Tracker App");
    this.db = Objects.requireNonNull(db, "db");
    this.txService = Objects.requireNonNull(txService, "txService");
    this.budgetService = Objects.requireNonNull(budgetService, "budgetService");
    this.reportService = Objects.requireNonNull(reportService, "reportService");
    this.clock = Objects.requireNonNull(clock, "clock");

    setDefaultCloseOperation(DISPOSE_ON_CLOSE);
    setPreferredSize(new Dimension(1040, 700));

    recurringService.generateDueUpTo(LocalDate.now(clock));

    final JPanel topBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 6));
    topBar.add(balanceHeader);
    final JButton addTxBtn = new JButton("Add Expense/Income");
    addTxBtn.addActionListener(e -> quickAddTransaction());
    final JButton exportCsvBtn = new JButton("Export CSV");
    exportCsvBtn.addActionListener(e -> exportCsvDialog());
    final JButton backupBtn = new JButton("Backup DB");
    backupBtn.addActionListener(e -> backupDialog());
    topBar.add(addTxBtn);
    topBar.add(exportCsvBtn);
    topBar.add(backupBtn);

    final JTabbedPane tabs = new JTabbedPane();
    tabs.addTab("Transactions", new JScrollPane(new JTable(txTableModel)));
    tabs.addTab("Monthly Budgets", new JScrollPane(budgetBarsPanel));

    final JPanel root = new JPanel(new BorderLayout(8, 8));
    root.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
    root.add(topBar, BorderLayout.NORTH);
    root.add(tabs, BorderLayout.CENTER);
    root.add(chartsPanel, BorderLayout.SOUTH);
    setContentPane(root);

    refreshDashboard();
    pack();
    setLocationRelativeTo(null);
  }

  private void quickAddTransaction() {
    List<TransactionService.AccountView> accs = txService.listAccounts();
    if (accs.isEmpty()) {
      JOptionPane.showMessageDialog(this, "No accounts exist yet.");
      return;
    }
    String amtRaw = JOptionPane.showInputDialog(this, "Amount (- for expense, + for income):", "-12.50");
    if (amtRaw == null || amtRaw.isBlank()) {
      return;
    }
    try {
      Money m = Money.parseDollars(amtRaw);
      txService.recordTransaction(
          accs.get(0).id(), null, m.cents(), LocalDate.now(clock), "Manual Entry", "", "ui");
      refreshDashboard();
    } catch (BudgetException ex) {
      JOptionPane.showMessageDialog(this, ex.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
    }
  }

  private void exportCsvDialog() {
    JFileChooser chooser = new JFileChooser();
    if (chooser.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
      try {
        String csv = reportService.exportCsv(txService.findTransactions(null, null, null, ""));
        Files.writeString(chooser.getSelectedFile().toPath(), csv, StandardCharsets.UTF_8);
      } catch (Exception ex) {
        JOptionPane.showMessageDialog(this, ex.getMessage(), "Export Error", JOptionPane.ERROR_MESSAGE);
      }
    }
  }

  private void backupDialog() {
    JFileChooser chooser = new JFileChooser();
    if (chooser.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
      try {
        db.backupTo(chooser.getSelectedFile().toPath());
        JOptionPane.showMessageDialog(this, "Backup saved cleanly.");
      } catch (BudgetException ex) {
        JOptionPane.showMessageDialog(this, ex.getMessage(), "Backup Error", JOptionPane.ERROR_MESSAGE);
      }
    }
  }

  void refreshDashboard() {
    balanceHeader.setText(
        "Net Balance: " + new Money(txService.totalBalanceCents()).format()
            + " | Invariant OK=" + reportService.verifyBalanceInvariant());

    txTableModel.setRowCount(0);
    for (TransactionService.TransactionView tx : txService.findTransactions(null, null, null, "")) {
      txTableModel.addRow(
          new Object[] {
            tx.id(),
            tx.txDate(),
            tx.accountName(),
            tx.categoryName(),
            new Money(tx.amountCents()).format(),
            tx.payee(),
            tx.tags()
          });
    }

    YearMonth nowMonth = YearMonth.now(clock);
    budgetBarsPanel.removeAll();
    for (BudgetService.BudgetStatus st : budgetService.evaluateMonth(nowMonth)) {
      JProgressBar bar = new JProgressBar(0, 100);
      bar.setValue(Math.min(100, st.percentUsed()));
      bar.setStringPainted(true);
      bar.setString(
          st.categoryName()
              + ": "
              + new Money(st.spentCents()).format()
              + " / "
              + new Money(st.limitCents()).format()
              + " ["
              + st.alertLevel()
              + "]");
      bar.setForeground(
          st.alertLevel() == BudgetService.AlertLevel.EXCEEDED_100
              ? Color.RED
              : (st.alertLevel() == BudgetService.AlertLevel.WARNING_80
                  ? new Color(217, 119, 6)
                  : new Color(16, 185, 129)));
      budgetBarsPanel.add(bar);
    }
    budgetBarsPanel.revalidate();
    budgetBarsPanel.repaint();

    chartsPanel.updateSeries(
        reportService.categoryExpensePie(nowMonth.atDay(1), nowMonth.atEndOfMonth()),
        reportService.monthlyIncomeExpenseBars(
            nowMonth.minusMonths(5).atDay(1), nowMonth.atEndOfMonth()),
        reportService.netBalanceTimeline());
  }

  int transactionRowCount() {
    return txTableModel.getRowCount();
  }
}
