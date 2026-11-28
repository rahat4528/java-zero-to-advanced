package dev.javaprojects.budgettracker;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Generates chart series (category expense pie, monthly income vs expense bars, running balance
 * curve), invariant verification, and column-mapped CSV import/export cleanly.
 */
public final class ReportService {
  /** Category slice fed to Java2D pie chart. */
  public record PieSlice(String categoryName, long expenseCents) {}

  /** Monthly summary fed to Java2D dual-bar chart. */
  public record MonthlyBar(YearMonth month, long incomeCents, long expenseCents) {}

  /** Ordered date balance datum fed to Java2D net-worth curve. */
  public record BalancePoint(LocalDate date, long netBalanceCents) {}

  /** Explicit 0-based CSV column indices supplied during flexible CSV import mapping. */
  public record CsvColumnMap(
      int dateCol, int amountCol, int payeeCol, int categoryCol, int noteCol, boolean hasHeader) {}

  /** Outcome of a column-mapped CSV import including skipped malformed line numbers. */
  public record CsvImportResult(int importedCount, List<String> rowErrors) {}

  private final Database db;
  private final TransactionService txService;

  /** Constructs a report & CSV service backed by {@code db}. */
  public ReportService(Database db, TransactionService txService) {
    this.db = Objects.requireNonNull(db, "db");
    this.txService = Objects.requireNonNull(txService, "txService");
  }

  /** Aggregates expense totals by top-level/assigned category inside {@code [from, to]}. */
  public List<PieSlice> categoryExpensePie(LocalDate fromInclusive, LocalDate toInclusive) {
    final String sql =
        """
        SELECT COALESCE(c.name, 'Uncategorized'), SUM(-t.amount_cents) AS spent
        FROM transactions t
        LEFT JOIN categories c ON c.id = t.category_id
        WHERE t.amount_cents < 0
          AND t.transfer_group_id IS NULL
          AND t.tx_date >= ? AND t.tx_date <= ?
        GROUP BY c.name
        HAVING spent > 0
        ORDER BY spent DESC
        """;
    try (Connection conn = db.openConnection();
        PreparedStatement stmt = conn.prepareStatement(sql)) {
      stmt.setString(1, fromInclusive.toString());
      stmt.setString(2, toInclusive.toString());
      final List<PieSlice> out = new ArrayList<>();
      try (ResultSet rs = stmt.executeQuery()) {
        while (rs.next()) {
          out.add(new PieSlice(rs.getString(1), rs.getLong(2)));
        }
      }
      return List.copyOf(out);
    } catch (SQLException ex) {
      throw new BudgetException("Failed computing category pie report", ex);
    }
  }

  /** Computes monthly non-transfer income vs expense bar series inside {@code [from, to]}. */
  public List<MonthlyBar> monthlyIncomeExpenseBars(
      LocalDate fromInclusive, LocalDate toInclusive) {
    final String sql =
        """
        SELECT SUBSTR(tx_date, 1, 7) AS ym,
               SUM(CASE WHEN amount_cents > 0 THEN amount_cents ELSE 0 END) AS inc,
               SUM(CASE WHEN amount_cents < 0 THEN -amount_cents ELSE 0 END) AS exp
        FROM transactions
        WHERE transfer_group_id IS NULL AND tx_date >= ? AND tx_date <= ?
        GROUP BY ym
        ORDER BY ym ASC
        """;
    try (Connection conn = db.openConnection();
        PreparedStatement stmt = conn.prepareStatement(sql)) {
      stmt.setString(1, fromInclusive.toString());
      stmt.setString(2, toInclusive.toString());
      final List<MonthlyBar> out = new ArrayList<>();
      try (ResultSet rs = stmt.executeQuery()) {
        while (rs.next()) {
          out.add(
              new MonthlyBar(
                  YearMonth.parse(rs.getString("ym")),
                  rs.getLong("inc"),
                  rs.getLong("exp")));
        }
      }
      return List.copyOf(out);
    } catch (SQLException ex) {
      throw new BudgetException("Failed computing monthly bar series", ex);
    }
  }

  /** Computes running cumulative balance points chronologically across all accounts. */
  public List<BalancePoint> netBalanceTimeline() {
    final String openingSql = "SELECT COALESCE(SUM(opening_cents), 0) FROM accounts";
    final String dailySql =
        """
        SELECT tx_date, SUM(amount_cents) AS delta
        FROM transactions
        GROUP BY tx_date
        ORDER BY tx_date ASC
        """;
    try (Connection conn = db.openConnection()) {
      long running = 0L;
      try (PreparedStatement s = conn.prepareStatement(openingSql);
          ResultSet rs = s.executeQuery()) {
        if (rs.next()) {
          running = rs.getLong(1);
        }
      }
      final List<BalancePoint> points = new ArrayList<>();
      try (PreparedStatement s = conn.prepareStatement(dailySql);
          ResultSet rs = s.executeQuery()) {
        while (rs.next()) {
          running += rs.getLong("delta");
          points.add(new BalancePoint(LocalDate.parse(rs.getString("tx_date")), running));
        }
      }
      return List.copyOf(points);
    } catch (SQLException ex) {
      throw new BudgetException("Failed computing balance timeline", ex);
    }
  }

  /** Verifies exact conservation invariant: account balances == sum(opening) + sum(tx). */
  public boolean verifyBalanceInvariant() {
    final String openSql = "SELECT COALESCE(SUM(opening_cents), 0) FROM accounts";
    final String txSql = "SELECT COALESCE(SUM(amount_cents), 0) FROM transactions";
    try (Connection conn = db.openConnection();
        PreparedStatement openStmt = conn.prepareStatement(openSql);
        PreparedStatement txStmt = conn.prepareStatement(txSql)) {
      long openings = 0L;
      try (ResultSet rs = openStmt.executeQuery()) {
        if (rs.next()) {
          openings = rs.getLong(1);
        }
      }
      long txSum = 0L;
      try (ResultSet rs = txStmt.executeQuery()) {
        if (rs.next()) {
          txSum = rs.getLong(1);
        }
      }
      return txService.totalBalanceCents() == openings + txSum;
    } catch (SQLException ex) {
      throw new BudgetException("Failed verifying ledger invariant", ex);
    }
  }

  /** Exports filtered transactions cleanly as UTF-8 RFC 4180 CSV. */
  public String exportCsv(List<TransactionService.TransactionView> rows) {
    final StringBuilder sb = new StringBuilder("id,date,account,category,amount,payee,tags,note\n");
    for (TransactionService.TransactionView row : rows) {
      sb.append(row.id())
          .append(',')
          .append(row.txDate())
          .append(',')
          .append(csvCell(row.accountName()))
          .append(',')
          .append(csvCell(row.categoryName()))
          .append(',')
          .append(String.format(Locale.ROOT, "%.2f", row.amountCents() / 100.0))
          .append(',')
          .append(csvCell(row.payee()))
          .append(',')
          .append(csvCell(row.tags()))
          .append(',')
          .append(csvCell(row.note()))
          .append('\n');
    }
    return sb.toString();
  }

  /** Imports CSV text using explicit column mapping, skipping bad rows and reporting line numbers. */
  public CsvImportResult importMappedCsv(
      String csvText, long targetAccountId, CsvColumnMap map) {
    Objects.requireNonNull(map, "map");
    if (csvText == null || csvText.isBlank()) {
      return new CsvImportResult(0, List.of());
    }
    final Map<String, Long> categoryByName = new LinkedHashMap<>();
    for (TransactionService.CategoryView cat : txService.listCategories()) {
      categoryByName.put(cat.name().toLowerCase(Locale.ROOT), cat.id());
    }

    List<List<String>> rows = parseCsvRows(csvText.replace("\r\n", "\n").replace("\r", "\n"));
    final List<String> errors = new ArrayList<>();
    int imported = 0;

    for (int rowIdx = 0; rowIdx < rows.size(); rowIdx++) {
      if (rowIdx == 0 && map.hasHeader()) {
        continue;
      }
      List<String> cols = rows.get(rowIdx);
      if (cols.isEmpty() || (cols.size() == 1 && cols.get(0).isBlank())) {
        continue;
      }
      int maxRequired =
          Math.max(
              Math.max(map.dateCol(), map.amountCol()),
              Math.max(map.payeeCol(), Math.max(map.categoryCol(), map.noteCol())));
      if (cols.size() <= maxRequired) {
        errors.add("Line " + (rowIdx + 1) + ": missing mapped column(s)");
        continue;
      }
      try {
        LocalDate date = LocalDate.parse(cols.get(map.dateCol()).trim());
        long cents = Money.parseDollars(cols.get(map.amountCol())).cents();
        String payee = cols.get(map.payeeCol()).trim();
        String catName = cols.get(map.categoryCol()).trim();
        String note = cols.get(map.noteCol()).trim();
        Long catId =
            catName.isEmpty() ? null : categoryByName.get(catName.toLowerCase(Locale.ROOT));
        if (catId == null && !catName.isEmpty()) {
          TransactionService.CategoryKind kind =
              cents >= 0
                  ? TransactionService.CategoryKind.INCOME
                  : TransactionService.CategoryKind.EXPENSE;
          catId = txService.createCategory(catName, null, kind).id();
          categoryByName.put(catName.toLowerCase(Locale.ROOT), catId);
        }
        txService.recordTransaction(targetAccountId, catId, cents, date, payee, note, "csv");
        imported++;
      } catch (RuntimeException ex) {
        errors.add("Line " + (rowIdx + 1) + ": " + ex.getMessage());
      }
    }
    return new CsvImportResult(imported, List.copyOf(errors));
  }

  private static String csvCell(String raw) {
    String val = raw == null ? "" : raw;
    if (val.contains(",") || val.contains("\"") || val.contains("\n")) {
      return '"' + val.replace("\"", "\"\"") + '"';
    }
    return val;
  }

  private static List<List<String>> parseCsvRows(String input) {
    final List<List<String>> rows = new ArrayList<>();
    List<String> current = new ArrayList<>();
    StringBuilder cell = new StringBuilder();
    boolean inQuotes = false;
    for (int index = 0; index < input.length(); index++) {
      char ch = input.charAt(index);
      if (inQuotes) {
        if (ch == '"') {
          if (index + 1 < input.length() && input.charAt(index + 1) == '"') {
            cell.append('"');
            index++;
          } else {
            inQuotes = false;
          }
        } else {
          cell.append(ch);
        }
      } else if (ch == '"') {
        inQuotes = true;
      } else if (ch == ',') {
        current.add(cell.toString());
        cell.setLength(0);
      } else if (ch == '\n') {
        current.add(cell.toString());
        cell.setLength(0);
        rows.add(current);
        current = new ArrayList<>();
      } else {
        cell.append(ch);
      }
    }
    if (cell.length() > 0 || !current.isEmpty()) {
      current.add(cell.toString());
      rows.add(current);
    }
    return rows;
  }
}
