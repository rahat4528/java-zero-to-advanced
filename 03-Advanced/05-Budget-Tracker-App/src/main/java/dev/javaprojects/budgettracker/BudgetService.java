package dev.javaprojects.budgettracker;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.YearMonth;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Evaluates monthly category expense limits using recursive hierarchical category roll-ups and
 * flags 80% warning and 100% exceeded thresholds cleanly.
 */
public final class BudgetService {
  /** Threshold status returned for each budgeted category. */
  public enum AlertLevel {
    OK,
    WARNING_80,
    EXCEEDED_100
  }

  /** Monthly progress summary for one category and all descendant subcategories. */
  public record BudgetStatus(
      long categoryId,
      String categoryName,
      YearMonth month,
      long limitCents,
      long spentCents,
      int percentUsed,
      AlertLevel alertLevel) {}

  private final Database db;

  /** Constructs a monthly budget evaluator backed by {@code db}. */
  public BudgetService(Database db) {
    this.db = Objects.requireNonNull(db, "db");
  }

  /** Upserts a monthly category budget limit (in cents) inside an explicit transaction. */
  public void setMonthlyBudget(long categoryId, YearMonth month, long limitCents) {
    Objects.requireNonNull(month, "month");
    if (limitCents < 0L) {
      throw new BudgetException("Budget limit must be >= 0 cents: " + limitCents);
    }
    final String sql =
        """
        INSERT INTO budgets (category_id, year_month, limit_cents)
        VALUES (?, ?, ?)
        ON CONFLICT(category_id, year_month) DO UPDATE SET limit_cents = excluded.limit_cents
        """;
    try (Connection conn = db.openConnection()) {
      conn.setAutoCommit(false);
      try (PreparedStatement stmt = conn.prepareStatement(sql)) {
        stmt.setLong(1, categoryId);
        stmt.setString(2, month.toString());
        stmt.setLong(3, limitCents);
        stmt.executeUpdate();
        conn.commit();
      } catch (SQLException ex) {
        Database.rollbackQuietly(conn, ex);
        throw new BudgetException("Failed setting monthly budget: " + ex.getMessage(), ex);
      }
    } catch (SQLException ex) {
      throw new BudgetException("Database error setting monthly budget", ex);
    }
  }

  /**
   * Computes spending and alert levels across all configured budgets for {@code month}, rolling up
   * descendant subcategory expenses into ancestor parent budgets automatically.
   */
  public List<BudgetStatus> evaluateMonth(YearMonth month) {
    Objects.requireNonNull(month, "month");
    String startDate = month.atDay(1).toString();
    String endDate = month.atEndOfMonth().toString();

    final String catSql = "SELECT id, name, parent_id FROM categories";
    final String spendSql =
        """
        SELECT category_id, COALESCE(SUM(CASE WHEN amount_cents < 0 THEN -amount_cents ELSE 0 END), 0)
        FROM transactions
        WHERE tx_date >= ? AND tx_date <= ? AND category_id IS NOT NULL
        GROUP BY category_id
        """;
    final String budgetSql =
        """
        SELECT b.category_id, c.name, b.limit_cents
        FROM budgets b
        JOIN categories c ON c.id = b.category_id
        WHERE b.year_month = ?
        ORDER BY LOWER(c.name)
        """;

    try (Connection conn = db.openConnection()) {
      final Map<Long, List<Long>> childrenByParent = new HashMap<>();
      try (PreparedStatement stmt = conn.prepareStatement(catSql);
          ResultSet rs = stmt.executeQuery()) {
        while (rs.next()) {
          long id = rs.getLong("id");
          long parent = rs.getLong("parent_id");
          if (!rs.wasNull()) {
            childrenByParent.computeIfAbsent(parent, ignored -> new ArrayList<>()).add(id);
          }
        }
      }

      final Map<Long, Long> directSpend = new HashMap<>();
      try (PreparedStatement stmt = conn.prepareStatement(spendSql)) {
        stmt.setString(1, startDate);
        stmt.setString(2, endDate);
        try (ResultSet rs = stmt.executeQuery()) {
          while (rs.next()) {
            directSpend.put(rs.getLong(1), rs.getLong(2));
          }
        }
      }

      final List<BudgetStatus> out = new ArrayList<>();
      try (PreparedStatement stmt = conn.prepareStatement(budgetSql)) {
        stmt.setString(1, month.toString());
        try (ResultSet rs = stmt.executeQuery()) {
          while (rs.next()) {
            long catId = rs.getLong("category_id");
            String catName = rs.getString("name");
            long limit = rs.getLong("limit_cents");
            long spent = sumSubtreeSpend(catId, childrenByParent, directSpend);
            int pct = limit == 0L ? (spent > 0 ? 100 : 0) : (int) ((spent * 100L) / limit);
            AlertLevel level =
                spent >= limit && (spent > 0 || limit == 0)
                    ? AlertLevel.EXCEEDED_100
                    : (limit > 0 && spent * 100L >= limit * 80L
                        ? AlertLevel.WARNING_80
                        : AlertLevel.OK);
            out.add(new BudgetStatus(catId, catName, month, limit, spent, pct, level));
          }
        }
      }
      return List.copyOf(out);
    } catch (SQLException ex) {
      throw new BudgetException("Failed evaluating monthly budgets", ex);
    }
  }

  private static long sumSubtreeSpend(
      long rootCatId,
      Map<Long, List<Long>> childrenByParent,
      Map<Long, Long> directSpend) {
    long total = 0L;
    final Set<Long> visited = new HashSet<>();
    final Deque<Long> queue = new ArrayDeque<>();
    queue.add(rootCatId);
    while (!queue.isEmpty()) {
      long current = queue.removeFirst();
      if (!visited.add(current)) {
        continue;
      }
      total += directSpend.getOrDefault(current, 0L);
      for (Long child : childrenByParent.getOrDefault(current, List.of())) {
        queue.addLast(child);
      }
    }
    return total;
  }
}
