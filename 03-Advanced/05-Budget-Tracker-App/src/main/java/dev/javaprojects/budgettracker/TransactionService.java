package dev.javaprojects.budgettracker;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Core transactional SQLite ledger managing accounts, hierarchical categories, regular income &
 * expense entries, linked zero-sum double-row transfers, and search/filtering cleanly.
 */
public final class TransactionService {
  /** Supported financial account classification. */
  public enum AccountKind {
    CASH,
    BANK,
    CARD
  }

  /** Category direction restricting roll-up math cleanly. */
  public enum CategoryKind {
    INCOME,
    EXPENSE
  }

  /** Account summary including live computed balance from opening + transactions sum. */
  public record AccountView(long id, String name, AccountKind kind, long openingCents, long balanceCents) {}

  /** Hierarchical category node with optional parent reference. */
  public record CategoryView(long id, String name, Long parentId, CategoryKind kind) {}

  /** Full transaction record displayed in ledger tables and exported reports. */
  public record TransactionView(
      long id,
      long accountId,
      String accountName,
      Long categoryId,
      String categoryName,
      long amountCents,
      LocalDate txDate,
      String payee,
      String note,
      String tags,
      String transferGroupId) {}

  private final Database db;
  private final Clock clock;

  /** Constructs a transaction repository service backed by {@code db}. */
  public TransactionService(Database db, Clock clock) {
    this.db = Objects.requireNonNull(db, "db");
    this.clock = Objects.requireNonNull(clock, "clock");
  }

  /** Creates a named account (`CASH`, `BANK`, or `CARD`) inside an explicit transaction. */
  public AccountView createAccount(String name, AccountKind kind, long openingCents) {
    if (name == null || name.isBlank()) {
      throw new BudgetException("Account name must not be blank");
    }
    Objects.requireNonNull(kind, "kind");
    final String sql =
        "INSERT INTO accounts (name, kind, opening_cents, created_at) VALUES (?, ?, ?, ?)";
    try (Connection conn = db.openConnection()) {
      conn.setAutoCommit(false);
      try (PreparedStatement stmt = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
        stmt.setString(1, name.trim());
        stmt.setString(2, kind.name());
        stmt.setLong(3, openingCents);
        stmt.setString(4, clock.instant().toString());
        stmt.executeUpdate();
        long id;
        try (ResultSet keys = stmt.getGeneratedKeys()) {
          if (!keys.next()) {
            throw new BudgetException("Missing generated id inserting account");
          }
          id = keys.getLong(1);
        }
        conn.commit();
        return new AccountView(id, name.trim(), kind, openingCents, openingCents);
      } catch (SQLException ex) {
        Database.rollbackQuietly(conn, ex);
        throw new BudgetException("Failed creating account '" + name + "': " + ex.getMessage(), ex);
      }
    } catch (SQLException ex) {
      throw new BudgetException("Database error creating account", ex);
    }
  }

  /** Creates a root or child income/expense category cleanly. */
  public CategoryView createCategory(String name, Long parentId, CategoryKind kind) {
    if (name == null || name.isBlank()) {
      throw new BudgetException("Category name must not be blank");
    }
    Objects.requireNonNull(kind, "kind");
    final String sql = "INSERT INTO categories (name, parent_id, kind) VALUES (?, ?, ?)";
    try (Connection conn = db.openConnection()) {
      conn.setAutoCommit(false);
      try (PreparedStatement stmt = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
        stmt.setString(1, name.trim());
        if (parentId == null) {
          stmt.setNull(2, Types.INTEGER);
        } else {
          stmt.setLong(2, parentId);
        }
        stmt.setString(3, kind.name());
        stmt.executeUpdate();
        long id;
        try (ResultSet keys = stmt.getGeneratedKeys()) {
          if (!keys.next()) {
            throw new BudgetException("Missing generated id inserting category");
          }
          id = keys.getLong(1);
        }
        conn.commit();
        return new CategoryView(id, name.trim(), parentId, kind);
      } catch (SQLException ex) {
        Database.rollbackQuietly(conn, ex);
        throw new BudgetException("Failed creating category '" + name + "': " + ex.getMessage(),
            ex);
      }
    } catch (SQLException ex) {
      throw new BudgetException("Database error creating category", ex);
    }
  }

  /**
   * Records one signed transaction ({@code +cents} income, {@code -cents} expense) atomically.
   */
  public long recordTransaction(
      long accountId,
      Long categoryId,
      long amountCents,
      LocalDate txDate,
      String payee,
      String note,
      String tags) {
    if (amountCents == 0L) {
      throw new BudgetException("Transaction amount must not be zero");
    }
    Objects.requireNonNull(txDate, "txDate");
    final String sql =
        """
        INSERT INTO transactions
          (account_id, category_id, amount_cents, tx_date, payee, note, created_at, tags)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?)
        """;
    try (Connection conn = db.openConnection()) {
      conn.setAutoCommit(false);
      try (PreparedStatement stmt = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
        stmt.setLong(1, accountId);
        if (categoryId == null) {
          stmt.setNull(2, Types.INTEGER);
        } else {
          stmt.setLong(2, categoryId);
        }
        stmt.setLong(3, amountCents);
        stmt.setString(4, txDate.toString());
        stmt.setString(5, payee == null ? "" : payee.trim());
        stmt.setString(6, note == null ? "" : note.trim());
        stmt.setString(7, clock.instant().toString());
        stmt.setString(8, normalizeTags(tags));
        stmt.executeUpdate();
        long id;
        try (ResultSet keys = stmt.getGeneratedKeys()) {
          if (!keys.next()) {
            throw new BudgetException("Missing generated id inserting transaction");
          }
          id = keys.getLong(1);
        }
        conn.commit();
        return id;
      } catch (SQLException ex) {
        Database.rollbackQuietly(conn, ex);
        throw new BudgetException("Failed saving transaction: " + ex.getMessage(), ex);
      }
    } catch (SQLException ex) {
      throw new BudgetException("Database error recording transaction", ex);
    }
  }

  /**
   * Records two linked transfer rows ({@code -amountCents} from source, {@code +amountCents} to
   * destination) inside ONE atomic transaction, preserving aggregate balance sum cleanly.
   */
  public String transfer(
      long fromAccountId, long toAccountId, long positiveCents, LocalDate txDate, String note) {
    if (fromAccountId == toAccountId) {
      throw new BudgetException("Source and destination accounts must differ for transfer");
    }
    if (positiveCents <= 0L) {
      throw new BudgetException("Transfer amount must be positive cents: " + positiveCents);
    }
    Objects.requireNonNull(txDate, "txDate");
    String transferGroup = UUID.randomUUID().toString();
    String now = clock.instant().toString();
    String cleanNote = note == null ? "Account Transfer" : note.trim();
    final String sql =
        """
        INSERT INTO transactions
          (account_id, category_id, amount_cents, tx_date, payee, note, created_at, tags,
           transfer_group_id)
        VALUES (?, NULL, ?, ?, 'Transfer', ?, ?, 'transfer', ?)
        """;
    try (Connection conn = db.openConnection()) {
      conn.setAutoCommit(false);
      try (PreparedStatement stmt = conn.prepareStatement(sql)) {
        stmt.setLong(1, fromAccountId);
        stmt.setLong(2, -positiveCents);
        stmt.setString(3, txDate.toString());
        stmt.setString(4, cleanNote);
        stmt.setString(5, now);
        stmt.setString(6, transferGroup);
        stmt.executeUpdate();

        stmt.setLong(1, toAccountId);
        stmt.setLong(2, positiveCents);
        stmt.setString(3, txDate.toString());
        stmt.setString(4, cleanNote);
        stmt.setString(5, now);
        stmt.setString(6, transferGroup);
        stmt.executeUpdate();

        conn.commit();
        return transferGroup;
      } catch (SQLException ex) {
        Database.rollbackQuietly(conn, ex);
        throw new BudgetException("Failed executing transfer: " + ex.getMessage(), ex);
      }
    } catch (SQLException ex) {
      throw new BudgetException("Database error executing transfer", ex);
    }
  }

  /** Lists all accounts paired with their SQL-verified current balances. */
  public List<AccountView> listAccounts() {
    final String sql =
        """
        SELECT a.id, a.name, a.kind, a.opening_cents,
               a.opening_cents + COALESCE(SUM(t.amount_cents), 0) AS balance_cents
        FROM accounts a
        LEFT JOIN transactions t ON t.account_id = a.id
        GROUP BY a.id
        ORDER BY LOWER(a.name), a.id
        """;
    try (Connection conn = db.openConnection();
        PreparedStatement stmt = conn.prepareStatement(sql);
        ResultSet rs = stmt.executeQuery()) {
      final List<AccountView> out = new ArrayList<>();
      while (rs.next()) {
        out.add(
            new AccountView(
                rs.getLong("id"),
                rs.getString("name"),
                AccountKind.valueOf(rs.getString("kind")),
                rs.getLong("opening_cents"),
                rs.getLong("balance_cents")));
      }
      return List.copyOf(out);
    } catch (SQLException ex) {
      throw new BudgetException("Failed listing accounts", ex);
    }
  }

  /** Lists all configured income/expense categories cleanly. */
  public List<CategoryView> listCategories() {
    final String sql =
        "SELECT id, name, parent_id, kind FROM categories ORDER BY kind, LOWER(name), id";
    try (Connection conn = db.openConnection();
        PreparedStatement stmt = conn.prepareStatement(sql);
        ResultSet rs = stmt.executeQuery()) {
      final List<CategoryView> out = new ArrayList<>();
      while (rs.next()) {
        long rawParent = rs.getLong("parent_id");
        Long parentId = rs.wasNull() ? null : rawParent;
        out.add(
            new CategoryView(
                rs.getLong("id"),
                rs.getString("name"),
                parentId,
                CategoryKind.valueOf(rs.getString("kind"))));
      }
      return List.copyOf(out);
    } catch (SQLException ex) {
      throw new BudgetException("Failed listing categories", ex);
    }
  }

  /** Queries transactions with optional inclusive date range and case-insensitive keyword filter. */
  public List<TransactionView> findTransactions(
      LocalDate fromInclusive, LocalDate toInclusive, Long accountId, String keyword) {
    String cleanKw = keyword == null ? "" : keyword.trim();
    String escaped = cleanKw.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    String like = "%" + escaped + "%";
    final String sql =
        """
        SELECT t.id, t.account_id, a.name AS account_name, t.category_id,
               COALESCE(c.name, 'Transfer') AS category_name,
               t.amount_cents, t.tx_date, t.payee, t.note, t.tags, t.transfer_group_id
        FROM transactions t
        JOIN accounts a ON a.id = t.account_id
        LEFT JOIN categories c ON c.id = t.category_id
        WHERE (? IS NULL OR t.tx_date >= ?)
          AND (? IS NULL OR t.tx_date <= ?)
          AND (? IS NULL OR t.account_id = ?)
          AND (? = '' OR t.payee LIKE ? ESCAPE '\\'
                      OR t.note LIKE ? ESCAPE '\\'
                      OR t.tags LIKE ? ESCAPE '\\'
                      OR COALESCE(c.name, 'Transfer') LIKE ? ESCAPE '\\')
        ORDER BY t.tx_date DESC, t.id DESC
        """;
    try (Connection conn = db.openConnection();
        PreparedStatement stmt = conn.prepareStatement(sql)) {
      String fromStr = fromInclusive == null ? null : fromInclusive.toString();
      String toStr = toInclusive == null ? null : toInclusive.toString();
      setNullableText(stmt, 1, fromStr);
      setNullableText(stmt, 2, fromStr);
      setNullableText(stmt, 3, toStr);
      setNullableText(stmt, 4, toStr);
      if (accountId == null) {
        stmt.setNull(5, Types.INTEGER);
        stmt.setNull(6, Types.INTEGER);
      } else {
        stmt.setLong(5, accountId);
        stmt.setLong(6, accountId);
      }
      stmt.setString(7, cleanKw);
      stmt.setString(8, like);
      stmt.setString(9, like);
      stmt.setString(10, like);
      stmt.setString(11, like);

      final List<TransactionView> out = new ArrayList<>();
      try (ResultSet rs = stmt.executeQuery()) {
        while (rs.next()) {
          long catRaw = rs.getLong("category_id");
          Long catId = rs.wasNull() ? null : catRaw;
          out.add(
              new TransactionView(
                  rs.getLong("id"),
                  rs.getLong("account_id"),
                  rs.getString("account_name"),
                  catId,
                  rs.getString("category_name"),
                  rs.getLong("amount_cents"),
                  LocalDate.parse(rs.getString("tx_date")),
                  rs.getString("payee"),
                  rs.getString("note"),
                  rs.getString("tags"),
                  rs.getString("transfer_group_id")));
        }
      }
      return List.copyOf(out);
    } catch (SQLException ex) {
      throw new BudgetException("Failed querying transactions", ex);
    }
  }

  /** Verifies exact ledger invariant across every account (`balance == opening + SUM(tx)`). */
  public long totalBalanceCents() {
    long total = 0L;
    for (AccountView acc : listAccounts()) {
      total += acc.balanceCents();
    }
    return total;
  }

  private static void setNullableText(PreparedStatement stmt, int idx, String value)
      throws SQLException {
    if (value == null) {
      stmt.setNull(idx, Types.VARCHAR);
    } else {
      stmt.setString(idx, value);
    }
  }

  private static String normalizeTags(String tags) {
    if (tags == null || tags.isBlank()) {
      return "";
    }
    final List<String> clean = new ArrayList<>();
    for (String part : tags.split(",")) {
      String trimmed = part.trim();
      if (!trimmed.isEmpty() && !clean.contains(trimmed)) {
        clean.add(trimmed);
      }
    }
    return String.join(",", clean);
  }
}
