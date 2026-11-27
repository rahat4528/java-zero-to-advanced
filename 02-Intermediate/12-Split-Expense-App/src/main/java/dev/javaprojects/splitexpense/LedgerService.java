package dev.javaprojects.splitexpense;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Transactional SQLite service coordinating expense groups (2–20 members), expense CRUD with
 * largest-remainder allocations, net balance computation, settlement recording, and CSV/MD export.
 */
public final class LedgerService {
  /** Minimum members allowed per group. */
  public static final int MIN_MEMBERS = 2;

  /** Maximum members allowed per group. */
  public static final int MAX_MEMBERS = 20;

  private final Database database;

  /** Constructs a ledger service backed by {@code database}. */
  public LedgerService(Database database) {
    this.database = Objects.requireNonNull(database, "database must not be null");
  }

  /** Creates a group containing 2–20 unique members inside one transaction. */
  public List<Member> createGroup(String groupName, List<String> memberNames) {
    if (groupName == null || groupName.isBlank()) {
      throw new SplitExpenseException("Group name must not be blank");
    }
    if (memberNames == null
        || memberNames.size() < MIN_MEMBERS
        || memberNames.size() > MAX_MEMBERS) {
      throw new SplitExpenseException(
          "Group must contain between " + MIN_MEMBERS + " and " + MAX_MEMBERS + " members");
    }
    Set<String> dedup = new HashSet<>();
    List<String> cleanMembers = new ArrayList<>(memberNames.size());
    for (String m : memberNames) {
      if (m == null || m.isBlank()) {
        throw new SplitExpenseException("Member name must not be blank");
      }
      String clean = m.trim();
      if (!dedup.add(clean.toLowerCase(Locale.ROOT))) {
        throw new SplitExpenseException("Duplicate member name in group: " + clean);
      }
      cleanMembers.add(clean);
    }

    String cleanGroup = groupName.trim();
    return database.inTransaction(
        conn -> {
          long groupId;
          try (PreparedStatement ps =
              conn.prepareStatement(
                  "INSERT INTO groups (name) VALUES (?)", Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, cleanGroup);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
              if (!keys.next()) {
                throw new SplitExpenseException("Failed reading generated group id");
              }
              groupId = keys.getLong(1);
            }
          } catch (SQLException ex) {
            throw new SplitExpenseException(
                "Could not create group '" + cleanGroup + "' (may already exist)", ex);
          }

          List<Member> members = new ArrayList<>(cleanMembers.size());
          try (PreparedStatement insMem =
              conn.prepareStatement(
                  "INSERT INTO members (group_id, name) VALUES (?, ?)",
                  Statement.RETURN_GENERATED_KEYS)) {
            for (String memberName : cleanMembers) {
              insMem.setLong(1, groupId);
              insMem.setString(2, memberName);
              insMem.executeUpdate();
              try (ResultSet memberKeys = insMem.getGeneratedKeys()) {
                if (!memberKeys.next()) {
                  throw new SplitExpenseException("Failed reading generated member id");
                }
                members.add(new Member(memberKeys.getLong(1), groupId, memberName));
              }
            }
          }
          return List.copyOf(members);
        });
  }

  /** Lists all members belonging to {@code groupId} ordered by ID. */
  public List<Member> listMembers(long groupId) {
    try (Connection conn = database.openConnection()) {
      return listMembersInConn(conn, groupId);
    } catch (SQLException ex) {
      throw new SplitExpenseException("Failed listing members for group #" + groupId, ex);
    }
  }

  /** Creates a persisted expense and stores its largest-remainder splits atomically. */
  public Expense addExpense(
      long groupId,
      long payerMemberId,
      String description,
      LocalDate date,
      long totalCents,
      SplitStrategy strategy) {
    Objects.requireNonNull(strategy, "strategy must not be null");
    Map<Long, Long> allocations = strategy.allocate(totalCents);
    validateAllocationsSum(allocations, totalCents);

    return database.inTransaction(
        conn -> {
          validateGroupParticipants(conn, groupId, payerMemberId, allocations.keySet());
          long expenseId;
          try (PreparedStatement ps =
              conn.prepareStatement(
                  """
                  INSERT INTO expenses
                    (group_id, payer_member_id, description, expense_date, total_cents)
                  VALUES (?, ?, ?, ?, ?)
                  """,
                  Statement.RETURN_GENERATED_KEYS)) {
            ps.setLong(1, groupId);
            ps.setLong(2, payerMemberId);
            ps.setString(3, cleanDesc(description));
            ps.setString(4, Objects.requireNonNull(date, "date must not be null").toString());
            ps.setLong(5, totalCents);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
              if (!keys.next()) {
                throw new SplitExpenseException("Failed retrieving generated expense id");
              }
              expenseId = keys.getLong(1);
            }
          }
          insertShares(conn, expenseId, allocations);
          return new Expense(
              expenseId, groupId, payerMemberId, cleanDesc(description), date, totalCents,
              allocations);
        });
  }

  /** Replaces an existing expense's amount, payer, metadata, and share breakdown cleanly. */
  public Expense editExpense(
      long expenseId,
      long payerMemberId,
      String description,
      LocalDate date,
      long totalCents,
      SplitStrategy strategy) {
    Objects.requireNonNull(strategy, "strategy must not be null");
    Map<Long, Long> allocations = strategy.allocate(totalCents);
    validateAllocationsSum(allocations, totalCents);

    return database.inTransaction(
        conn -> {
          long groupId = lookupExpenseGroup(conn, expenseId);
          validateGroupParticipants(conn, groupId, payerMemberId, allocations.keySet());
          try (PreparedStatement upd =
              conn.prepareStatement(
                  """
                  UPDATE expenses
                  SET payer_member_id = ?, description = ?, expense_date = ?, total_cents = ?
                  WHERE id = ?
                  """)) {
            upd.setLong(1, payerMemberId);
            upd.setString(2, cleanDesc(description));
            upd.setString(3, Objects.requireNonNull(date, "date must not be null").toString());
            upd.setLong(4, totalCents);
            upd.setLong(5, expenseId);
            upd.executeUpdate();
          }
          try (PreparedStatement delShares =
              conn.prepareStatement("DELETE FROM expense_shares WHERE expense_id = ?")) {
            delShares.setLong(1, expenseId);
            delShares.executeUpdate();
          }
          insertShares(conn, expenseId, allocations);
          return new Expense(
              expenseId, groupId, payerMemberId, cleanDesc(description), date, totalCents,
              allocations);
        });
  }

  /** Deletes an expense and cascades all its member share splits cleanly. */
  public boolean deleteExpense(long expenseId) {
    return database.inTransaction(
        conn -> {
          try (PreparedStatement ps = conn.prepareStatement("DELETE FROM expenses WHERE id = ?")) {
            ps.setLong(1, expenseId);
            return ps.executeUpdate() > 0;
          }
        });
  }

  /**
   * Records an actual repayment from debtor {@code fromMemberId} to creditor {@code
   * toMemberId}.
   */
  public Settlement recordSettlement(
      long groupId, long fromMemberId, long toMemberId, long amountCents, LocalDate date) {
    Settlement probe = new Settlement(0L, groupId, fromMemberId, toMemberId, amountCents, date);
    return database.inTransaction(
        conn -> {
          validateGroupParticipants(
              conn, groupId, fromMemberId, Set.of(fromMemberId, toMemberId));
          long id;
          try (PreparedStatement ps =
              conn.prepareStatement(
                  """
                  INSERT INTO settlements
                    (group_id, from_member_id, to_member_id, amount_cents, settled_date)
                  VALUES (?, ?, ?, ?, ?)
                  """,
                  Statement.RETURN_GENERATED_KEYS)) {
            ps.setLong(1, groupId);
            ps.setLong(2, probe.fromMemberId());
            ps.setLong(3, probe.toMemberId());
            ps.setLong(4, probe.amountCents());
            ps.setString(5, probe.date().toString());
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
              if (!keys.next()) {
                throw new SplitExpenseException("Failed retrieving settlement id");
              }
              id = keys.getLong(1);
            }
          }
          return new Settlement(
              id, groupId, probe.fromMemberId(), probe.toMemberId(), probe.amountCents(),
              probe.date());
        });
  }

  /**
   * Computes exact net balance per member in {@code groupId} ({@code paid - owed + settledOut -
   * settledIn}). Guaranteed to sum to zero across all group members.
   */
  public Map<Long, Long> computeNetBalances(long groupId) {
    try (Connection conn = database.openConnection()) {
      List<Member> members = listMembersInConn(conn, groupId);
      if (members.isEmpty()) {
        throw new SplitExpenseException("Group not found or has no members: #" + groupId);
      }
      Map<Long, Long> net = new LinkedHashMap<>();
      for (Member m : members) {
        net.put(m.id(), 0L);
      }
      try (PreparedStatement ps =
          conn.prepareStatement(
              "SELECT payer_member_id, total_cents FROM expenses WHERE group_id = ?")) {
        ps.setLong(1, groupId);
        try (ResultSet rs = ps.executeQuery()) {
          while (rs.next()) {
            long payer = rs.getLong(1);
            long total = rs.getLong(2);
            net.computeIfPresent(payer, (k, v) -> Math.addExact(v, total));
          }
        }
      }
      try (PreparedStatement ps =
          conn.prepareStatement(
              """
              SELECT es.member_id, es.share_cents
              FROM expense_shares es
              JOIN expenses e ON es.expense_id = e.id
              WHERE e.group_id = ?
              """)) {
        ps.setLong(1, groupId);
        try (ResultSet rs = ps.executeQuery()) {
          while (rs.next()) {
            long memberId = rs.getLong(1);
            long share = rs.getLong(2);
            net.computeIfPresent(memberId, (k, v) -> Math.subtractExact(v, share));
          }
        }
      }
      try (PreparedStatement ps =
          conn.prepareStatement(
              "SELECT from_member_id, to_member_id, amount_cents FROM settlements"
                  + " WHERE group_id = ?")) {
        ps.setLong(1, groupId);
        try (ResultSet rs = ps.executeQuery()) {
          while (rs.next()) {
            long from = rs.getLong(1);
            long to = rs.getLong(2);
            long amt = rs.getLong(3);
            net.computeIfPresent(from, (k, v) -> Math.addExact(v, amt));
            net.computeIfPresent(to, (k, v) -> Math.subtractExact(v, amt));
          }
        }
      }
      return net;
    } catch (SQLException ex) {
      throw new SplitExpenseException("Failed computing balances for group #" + groupId, ex);
    }
  }

  /** Computes greedy minimum-transfer settlement suggestions for {@code groupId}. */
  public List<Settler.Transfer> suggestSettlements(long groupId) {
    return Settler.computeTransfers(computeNetBalances(groupId));
  }

  /** Exports group net balances and suggested transfers as Markdown. */
  public String exportMarkdownSummary(long groupId) {
    List<Member> members = listMembers(groupId);
    Map<Long, String> names = new LinkedHashMap<>();
    for (Member m : members) {
      names.put(m.id(), m.name());
    }
    Map<Long, Long> balances = computeNetBalances(groupId);
    final List<Settler.Transfer> plan = Settler.computeTransfers(balances);

    StringBuilder sb = new StringBuilder();
    sb.append("## Group #").append(groupId).append(" Summary\n\n");
    sb.append("| Member | Net Balance |\n|---|---:|\n");
    for (Member m : members) {
      sb.append("| ")
          .append(m.name())
          .append(" | ")
          .append(new Money(balances.get(m.id())).format())
          .append(" |\n");
    }
    sb.append("\n### Settle-Up Plan\n");
    if (plan.isEmpty()) {
      sb.append("- All balances settled.\n");
    } else {
      for (Settler.Transfer t : plan) {
        sb.append("- **")
            .append(names.get(t.fromMemberId()))
            .append("** pays **")
            .append(names.get(t.toMemberId()))
            .append("**: ")
            .append(new Money(t.amountCents()).format())
            .append('\n');
      }
    }
    return sb.toString();
  }

  /** Exports group net balances as RFC-4180 CSV text. */
  public String exportCsvSummary(long groupId) {
    List<Member> members = listMembers(groupId);
    Map<Long, Long> balances = computeNetBalances(groupId);
    StringBuilder sb = new StringBuilder("member,net_balance\n");
    for (Member m : members) {
      String cell =
          m.name().contains(",") ? '"' + m.name().replace("\"", "\"\"") + '"' : m.name();
      String formattedBal = new Money(balances.get(m.id())).plainDecimal();
      sb.append(cell).append(',').append(formattedBal).append('\n');
    }
    return sb.toString();
  }

  private List<Member> listMembersInConn(Connection conn, long groupId) throws SQLException {
    try (PreparedStatement ps =
        conn.prepareStatement(
            "SELECT id, group_id, name FROM members WHERE group_id = ? ORDER BY id ASC")) {
      ps.setLong(1, groupId);
      try (ResultSet rs = ps.executeQuery()) {
        List<Member> list = new ArrayList<>();
        while (rs.next()) {
          list.add(new Member(rs.getLong(1), rs.getLong(2), rs.getString(3)));
        }
        return List.copyOf(list);
      }
    }
  }

  private void validateGroupParticipants(
      Connection conn, long groupId, long primaryId, Set<Long> memberIds) throws SQLException {
    List<Member> members = listMembersInConn(conn, groupId);
    if (members.isEmpty()) {
      throw new SplitExpenseException("Group not found: #" + groupId);
    }
    Set<Long> validIds = new HashSet<>();
    for (Member m : members) {
      validIds.add(m.id());
    }
    if (!validIds.contains(primaryId)) {
      throw new SplitExpenseException("Member #" + primaryId + " is not in group #" + groupId);
    }
    for (Long id : memberIds) {
      if (!validIds.contains(id)) {
        throw new SplitExpenseException("Participant #" + id + " is not in group #" + groupId);
      }
    }
  }

  private long lookupExpenseGroup(Connection conn, long expenseId) throws SQLException {
    try (PreparedStatement ps =
        conn.prepareStatement("SELECT group_id FROM expenses WHERE id = ?")) {
      ps.setLong(1, expenseId);
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next()) {
          throw new SplitExpenseException("Expense not found: #" + expenseId);
        }
        return rs.getLong(1);
      }
    }
  }

  private static void insertShares(
      Connection conn, long expenseId, Map<Long, Long> allocations) throws SQLException {
    try (PreparedStatement ps =
        conn.prepareStatement(
            "INSERT INTO expense_shares (expense_id, member_id, share_cents) VALUES (?, ?, ?)")) {
      for (Map.Entry<Long, Long> e : allocations.entrySet()) {
        ps.setLong(1, expenseId);
        ps.setLong(2, e.getKey());
        ps.setLong(3, e.getValue());
        ps.executeUpdate();
      }
    }
  }

  private static void validateAllocationsSum(Map<Long, Long> allocations, long totalCents) {
    long sum = 0L;
    for (Long val : allocations.values()) {
      sum = Math.addExact(sum, val);
    }
    if (sum != totalCents) {
      throw new SplitExpenseException("Allocation invariant broken");
    }
  }

  private static String cleanDesc(String description) {
    if (description == null || description.isBlank()) {
      throw new SplitExpenseException("Description must not be blank");
    }
    return description.trim();
  }
}
