package dev.javaprojects.budgettracker;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Generates idempotent weekly and monthly recurring transactions up to {@code asOfDate}, clamping
 * monthly target days (e.g. day 31 -> Feb 28 or Feb 29) and guarding against duplicate posting via
 * {@code UNIQUE(recurring_rule_id, tx_date)}.
 */
public final class RecurringService {
  /** Recurrence cadence supported by rules. */
  public enum Frequency {
    WEEKLY,
    MONTHLY
  }

  /** Stored recurring transaction definition. */
  public record RecurringRule(
      long id,
      long accountId,
      long categoryId,
      long amountCents,
      Frequency frequency,
      LocalDate startDate,
      int dayParam,
      String payee,
      String note,
      boolean active) {}

  private final Database db;
  private final Clock clock;

  /** Constructs a recurring transaction generator backed by {@code db}. */
  public RecurringService(Database db, Clock clock) {
    this.db = Objects.requireNonNull(db, "db");
    this.clock = Objects.requireNonNull(clock, "clock");
  }

  /** Persists a new weekly or monthly recurring rule inside an explicit transaction. */
  public RecurringRule createRule(
      long accountId,
      long categoryId,
      long amountCents,
      Frequency frequency,
      LocalDate startDate,
      int dayParam,
      String payee,
      String note) {
    if (amountCents == 0L) {
      throw new BudgetException("Recurring rule amount must not be zero");
    }
    Objects.requireNonNull(frequency, "frequency");
    Objects.requireNonNull(startDate, "startDate");
    int maxDay = frequency == Frequency.MONTHLY ? 31 : 7;
    if (dayParam < 1 || dayParam > maxDay) {
      throw new BudgetException("dayParam out of range 1.." + maxDay + ": " + dayParam);
    }
    final String sql =
        """
        INSERT INTO recurring_rules
          (account_id, category_id, amount_cents, frequency, start_date, day_param, payee, note,
           active)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?, 1)
        """;
    try (Connection conn = db.openConnection()) {
      conn.setAutoCommit(false);
      try (PreparedStatement stmt = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
        stmt.setLong(1, accountId);
        stmt.setLong(2, categoryId);
        stmt.setLong(3, amountCents);
        stmt.setString(4, frequency.name());
        stmt.setString(5, startDate.toString());
        stmt.setInt(6, dayParam);
        stmt.setString(7, payee == null ? "" : payee.trim());
        stmt.setString(8, note == null ? "" : note.trim());
        stmt.executeUpdate();
        long id;
        try (ResultSet keys = stmt.getGeneratedKeys()) {
          if (!keys.next()) {
            throw new BudgetException("Missing generated id for recurring rule");
          }
          id = keys.getLong(1);
        }
        conn.commit();
        return new RecurringRule(
            id,
            accountId,
            categoryId,
            amountCents,
            frequency,
            startDate,
            dayParam,
            payee == null ? "" : payee.trim(),
            note == null ? "" : note.trim(),
            true);
      } catch (SQLException ex) {
        Database.rollbackQuietly(conn, ex);
        throw new BudgetException("Failed creating recurring rule: " + ex.getMessage(), ex);
      }
    } catch (SQLException ex) {
      throw new BudgetException("Database error creating recurring rule", ex);
    }
  }

  /**
   * Generates all missing due occurrences up to {@code asOfDate} inside one atomic transaction.
   * Re-running on the same date inserts zero duplicate rows cleanly.
   */
  public int generateDueUpTo(LocalDate asOfDate) {
    Objects.requireNonNull(asOfDate, "asOfDate");
    final String listSql =
        """
        SELECT id, account_id, category_id, amount_cents, frequency, start_date, day_param,
               payee, note
        FROM recurring_rules WHERE active = 1
        """;
    final String insertSql =
        """
        INSERT OR IGNORE INTO transactions
          (account_id, category_id, amount_cents, tx_date, payee, note, created_at, tags,
           recurring_rule_id)
        VALUES (?, ?, ?, ?, ?, ?, ?, 'recurring', ?)
        """;
    String nowStr = clock.instant().toString();
    int createdCount = 0;

    try (Connection conn = db.openConnection()) {
      conn.setAutoCommit(false);
      try {
        final List<RecurringRule> rules = new ArrayList<>();
        try (PreparedStatement q = conn.prepareStatement(listSql);
            ResultSet rs = q.executeQuery()) {
          while (rs.next()) {
            rules.add(
                new RecurringRule(
                    rs.getLong("id"),
                    rs.getLong("account_id"),
                    rs.getLong("category_id"),
                    rs.getLong("amount_cents"),
                    Frequency.valueOf(rs.getString("frequency")),
                    LocalDate.parse(rs.getString("start_date")),
                    rs.getInt("day_param"),
                    rs.getString("payee"),
                    rs.getString("note"),
                    true));
          }
        }
        try (PreparedStatement ins = conn.prepareStatement(insertSql)) {
          for (RecurringRule rule : rules) {
            for (LocalDate dueDate : computeDueDates(rule, asOfDate)) {
              ins.setLong(1, rule.accountId());
              ins.setLong(2, rule.categoryId());
              ins.setLong(3, rule.amountCents());
              ins.setString(4, dueDate.toString());
              ins.setString(5, rule.payee());
              ins.setString(6, rule.note());
              ins.setString(7, nowStr);
              ins.setLong(8, rule.id());
              createdCount += ins.executeUpdate();
            }
          }
        }
        conn.commit();
        return createdCount;
      } catch (SQLException ex) {
        Database.rollbackQuietly(conn, ex);
        throw new BudgetException("Failed generating recurring transactions", ex);
      }
    } catch (SQLException ex) {
      throw new BudgetException("Database error generating recurring transactions", ex);
    }
  }

  /** Computes due occurrence dates in {@code [startDate, asOfDate]} clamping month-end days. */
  public static List<LocalDate> computeDueDates(RecurringRule rule, LocalDate asOfDate) {
    if (asOfDate.isBefore(rule.startDate())) {
      return List.of();
    }
    final List<LocalDate> dates = new ArrayList<>();
    if (rule.frequency() == Frequency.WEEKLY) {
      int targetDow = rule.dayParam();
      LocalDate cursor = rule.startDate();
      while (cursor.getDayOfWeek().getValue() != targetDow) {
        cursor = cursor.plusDays(1);
      }
      while (!cursor.isAfter(asOfDate)) {
        dates.add(cursor);
        cursor = cursor.plusWeeks(1);
      }
    } else {
      YearMonth startYm = YearMonth.from(rule.startDate());
      YearMonth endYm = YearMonth.from(asOfDate);
      YearMonth cursorYm = startYm;
      while (!cursorYm.isAfter(endYm)) {
        int clampedDay = Math.min(rule.dayParam(), cursorYm.lengthOfMonth());
        LocalDate occurrence = cursorYm.atDay(clampedDay);
        if (!occurrence.isBefore(rule.startDate()) && !occurrence.isAfter(asOfDate)) {
          dates.add(occurrence);
        }
        cursorYm = cursorYm.plusMonths(1);
      }
    }
    return List.copyOf(dates);
  }
}
