package dev.javaprojects.phonebook;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * JDBC repository providing CRUD, batched transactional imports, normalized search, duplicate
 * detection/merge, favorites, groups, paginated sorting, and soft-delete undo.
 */
public final class ContactRepository {
  private static final String INSERT_CONTACT_SQL =
      """
      INSERT INTO contacts (full_name, nickname, company, note, favorite, deleted,
                            created_at, updated_at)
      VALUES (?, ?, ?, ?, ?, 0, ?, ?)
      """;
  private static final String INSERT_PHONE_SQL =
      "INSERT INTO phones (contact_id, label, number, normalized) VALUES (?, ?, ?, ?)";
  private static final String INSERT_EMAIL_SQL =
      "INSERT INTO emails (contact_id, label, email) VALUES (?, ?, ?)";
  private static final String UPSERT_GROUP_SQL = "INSERT OR IGNORE INTO groups (name) VALUES (?)";
  private static final String SELECT_GROUP_ID_SQL = "SELECT id FROM groups WHERE name = ?";
  private static final String LINK_GROUP_SQL =
      "INSERT OR IGNORE INTO contact_groups (contact_id, group_id) VALUES (?, ?)";

  private final Database database;
  private final Clock clock;
  private final String defaultCountryCode;
  private final Deque<Long> deletedUndoStack = new ArrayDeque<>();

  /** Constructs a phonebook repository backed by {@code database}. */
  public ContactRepository(Database database, Clock clock, String defaultCountryCode) {
    this.database = Objects.requireNonNull(database, "database");
    this.clock = Objects.requireNonNull(clock, "clock");
    this.defaultCountryCode = defaultCountryCode == null ? "" : defaultCountryCode.trim();
  }

  /** Inserts one contact with phones, emails, and group links in a single transaction. */
  public Contact create(Contact.Draft draft) {
    Objects.requireNonNull(draft, "draft");
    String now = clock.instant().toString();
    try (Connection conn = database.openConnection()) {
      conn.setAutoCommit(false);
      try {
        long contactId = insertContactRow(conn, draft, now);
        insertChildren(conn, contactId, draft);
        conn.commit();
        return findById(contactId)
            .orElseThrow(() -> new PhonebookException("Created contact disappeared: " + contactId));
      } catch (SQLException ex) {
        Database.rollbackQuietly(conn, ex);
        throw new PhonebookException("Failed creating contact: " + draft.fullName(), ex);
      }
    } catch (SQLException ex) {
      throw new PhonebookException("Database error while creating contact", ex);
    }
  }

  /**
   * Imports many contacts in ONE transaction using reused {@link PreparedStatement}s for fast
   * bulk loading (10k+ rows).
   */
  public int importBatch(List<Contact.Draft> drafts) {
    Objects.requireNonNull(drafts, "drafts");
    if (drafts.isEmpty()) {
      return 0;
    }
    String now = clock.instant().toString();
    try (Connection conn = database.openConnection()) {
      conn.setAutoCommit(false);
      try (PreparedStatement contactStmt =
              conn.prepareStatement(INSERT_CONTACT_SQL, Statement.RETURN_GENERATED_KEYS);
          PreparedStatement phoneStmt = conn.prepareStatement(INSERT_PHONE_SQL);
          PreparedStatement emailStmt = conn.prepareStatement(INSERT_EMAIL_SQL);
          PreparedStatement upsertGroupStmt = conn.prepareStatement(UPSERT_GROUP_SQL);
          PreparedStatement selectGroupStmt = conn.prepareStatement(SELECT_GROUP_ID_SQL);
          PreparedStatement linkGroupStmt = conn.prepareStatement(LINK_GROUP_SQL)) {
        final Map<String, Long> groupCache = new HashMap<>();
        for (Contact.Draft draft : drafts) {
          contactStmt.setString(1, draft.fullName());
          contactStmt.setString(2, draft.nickname());
          contactStmt.setString(3, draft.company());
          contactStmt.setString(4, draft.note());
          contactStmt.setInt(5, draft.favorite() ? 1 : 0);
          contactStmt.setString(6, now);
          contactStmt.setString(7, now);
          contactStmt.executeUpdate();
          long id;
          try (ResultSet keys = contactStmt.getGeneratedKeys()) {
            if (!keys.next()) {
              throw new PhonebookException("Missing generated id during batch import");
            }
            id = keys.getLong(1);
          }
          for (Contact.LabeledValue phone : draft.phones()) {
            String normalized =
                phone.normalized() == null || phone.normalized().isBlank()
                    ? PhoneNormalizer.normalize(phone.value(), defaultCountryCode)
                    : phone.normalized();
            phoneStmt.setLong(1, id);
            phoneStmt.setString(2, phone.label());
            phoneStmt.setString(3, phone.value());
            phoneStmt.setString(4, normalized);
            phoneStmt.addBatch();
          }
          for (Contact.LabeledValue email : draft.emails()) {
            emailStmt.setLong(1, id);
            emailStmt.setString(2, email.label());
            emailStmt.setString(3, email.value());
            emailStmt.addBatch();
          }
          for (String group : draft.groups()) {
            String trimmed = group.trim();
            if (!trimmed.isEmpty()) {
              Long groupId = groupCache.get(trimmed);
              if (groupId == null) {
                upsertGroupStmt.setString(1, trimmed);
                upsertGroupStmt.executeUpdate();
                selectGroupStmt.setString(1, trimmed);
                try (ResultSet grs = selectGroupStmt.executeQuery()) {
                  if (grs.next()) {
                    groupId = grs.getLong(1);
                    groupCache.put(trimmed, groupId);
                  }
                }
              }
              if (groupId != null) {
                linkGroupStmt.setLong(1, id);
                linkGroupStmt.setLong(2, groupId);
                linkGroupStmt.addBatch();
              }
            }
          }
        }
        phoneStmt.executeBatch();
        emailStmt.executeBatch();
        linkGroupStmt.executeBatch();
        conn.commit();
        return drafts.size();
      } catch (SQLException ex) {
        Database.rollbackQuietly(conn, ex);
        throw new PhonebookException("Batch contact import failed", ex);
      }
    } catch (SQLException ex) {
      throw new PhonebookException("Database connection failed during batch import", ex);
    }
  }

  /** Fetches a single active or soft-deleted contact by primary id. */
  public Optional<Contact> findById(long id) {
    final String sql =
        """
        SELECT id, full_name, nickname, company, note, favorite, deleted, created_at, updated_at
        FROM contacts WHERE id = ?
        """;
    try (Connection conn = database.openConnection();
        PreparedStatement stmt = conn.prepareStatement(sql)) {
      stmt.setLong(1, id);
      try (ResultSet rs = stmt.executeQuery()) {
        if (!rs.next()) {
          return Optional.empty();
        }
        return Optional.of(hydrateRow(conn, rs));
      }
    } catch (SQLException ex) {
      throw new PhonebookException("Failed reading contact id=" + id, ex);
    }
  }

  /** Lists active contacts sorted by {@code name}, {@code company}, {@code recent}, or favorites. */
  public List<Contact> list(String sortBy, int page, int pageSize) {
    int safePage = Math.max(1, page);
    int safeSize = Math.max(1, Math.min(pageSize, 500));
    int offset = (safePage - 1) * safeSize;
    String orderKey = sortBy == null ? "name" : sortBy.trim().toLowerCase(Locale.ROOT);
    final String sql =
        switch (orderKey) {
          case "company" ->
              """
              SELECT id, full_name, nickname, company, note, favorite, deleted,
                     created_at, updated_at
              FROM contacts WHERE deleted = 0
              ORDER BY LOWER(company) ASC, LOWER(full_name) ASC, id ASC
              LIMIT ? OFFSET ?
              """;
          case "recent" ->
              """
              SELECT id, full_name, nickname, company, note, favorite, deleted,
                     created_at, updated_at
              FROM contacts WHERE deleted = 0
              ORDER BY updated_at DESC, id DESC
              LIMIT ? OFFSET ?
              """;
          case "favorites" ->
              """
              SELECT id, full_name, nickname, company, note, favorite, deleted,
                     created_at, updated_at
              FROM contacts WHERE deleted = 0
              ORDER BY favorite DESC, LOWER(full_name) ASC, id ASC
              LIMIT ? OFFSET ?
              """;
          default ->
              """
              SELECT id, full_name, nickname, company, note, favorite, deleted,
                     created_at, updated_at
              FROM contacts WHERE deleted = 0
              ORDER BY LOWER(full_name) ASC, id ASC
              LIMIT ? OFFSET ?
              """;
        };
    try (Connection conn = database.openConnection();
        PreparedStatement stmt = conn.prepareStatement(sql)) {
      stmt.setInt(1, safeSize);
      stmt.setInt(2, offset);
      return executeContactQuery(conn, stmt);
    } catch (SQLException ex) {
      throw new PhonebookException("Failed listing contacts", ex);
    }
  }

  /**
   * Searches active contacts safely via parameterized LIKE across name, nickname, company, raw
   * phone numbers, and digits-normalized numbers.
   */
  public List<Contact> search(String query) {
    String trimmed = query == null ? "" : query.trim();
    if (trimmed.isEmpty()) {
      return list("name", 1, 100);
    }
    String escaped = escapeLike(trimmed);
    String likePattern = "%" + escaped + "%";
    String digits = PhoneNormalizer.digitsOnly(trimmed);
    String digitPattern = digits.isEmpty() ? "\0never-match-empty-digits\0" : "%" + digits + "%";

    final String sql =
        """
        SELECT DISTINCT c.id, c.full_name, c.nickname, c.company, c.note, c.favorite,
                        c.deleted, c.created_at, c.updated_at
        FROM contacts c
        LEFT JOIN phones p ON p.contact_id = c.id
        WHERE c.deleted = 0
          AND (c.full_name LIKE ? ESCAPE '\\'
            OR c.nickname LIKE ? ESCAPE '\\'
            OR c.company LIKE ? ESCAPE '\\'
            OR p.number LIKE ? ESCAPE '\\'
            OR p.normalized LIKE ?)
        ORDER BY c.favorite DESC, LOWER(c.full_name) ASC, c.id ASC
        """;
    try (Connection conn = database.openConnection();
        PreparedStatement stmt = conn.prepareStatement(sql)) {
      stmt.setString(1, likePattern);
      stmt.setString(2, likePattern);
      stmt.setString(3, likePattern);
      stmt.setString(4, likePattern);
      stmt.setString(5, digitPattern);
      return executeContactQuery(conn, stmt);
    } catch (SQLException ex) {
      throw new PhonebookException("Failed searching contacts for: " + trimmed, ex);
    }
  }

  /** Lists active contacts belonging to the named group cleanly. */
  public List<Contact> findByGroup(String groupName) {
    if (groupName == null || groupName.isBlank()) {
      return List.of();
    }
    final String sql =
        """
        SELECT c.id, c.full_name, c.nickname, c.company, c.note, c.favorite,
               c.deleted, c.created_at, c.updated_at
        FROM contacts c
        JOIN contact_groups cg ON cg.contact_id = c.id
        JOIN groups g ON g.id = cg.group_id
        WHERE c.deleted = 0 AND LOWER(g.name) = LOWER(?)
        ORDER BY LOWER(c.full_name) ASC, c.id ASC
        """;
    try (Connection conn = database.openConnection();
        PreparedStatement stmt = conn.prepareStatement(sql)) {
      stmt.setString(1, groupName.trim());
      return executeContactQuery(conn, stmt);
    } catch (SQLException ex) {
      throw new PhonebookException("Failed finding contacts in group: " + groupName, ex);
    }
  }

  /** Sets or clears a contact's favorite flag inside an explicit transaction. */
  public boolean setFavorite(long id, boolean favorite) {
    final String sql = "UPDATE contacts SET favorite = ?, updated_at = ? WHERE id = ? AND deleted = 0";
    try (Connection conn = database.openConnection()) {
      conn.setAutoCommit(false);
      try (PreparedStatement stmt = conn.prepareStatement(sql)) {
        stmt.setInt(1, favorite ? 1 : 0);
        stmt.setString(2, clock.instant().toString());
        stmt.setLong(3, id);
        int updated = stmt.executeUpdate();
        conn.commit();
        return updated > 0;
      } catch (SQLException ex) {
        Database.rollbackQuietly(conn, ex);
        throw new PhonebookException("Failed updating favorite flag for id=" + id, ex);
      }
    } catch (SQLException ex) {
      throw new PhonebookException("Database error toggling favorite", ex);
    }
  }

  /** Marks an active contact as soft-deleted and pushes its id onto the undo stack. */
  public boolean softDelete(long id) {
    final String sql = "UPDATE contacts SET deleted = 1, updated_at = ? WHERE id = ? AND deleted = 0";
    try (Connection conn = database.openConnection()) {
      conn.setAutoCommit(false);
      try (PreparedStatement stmt = conn.prepareStatement(sql)) {
        stmt.setString(1, clock.instant().toString());
        stmt.setLong(2, id);
        int updated = stmt.executeUpdate();
        conn.commit();
        if (updated > 0) {
          deletedUndoStack.push(id);
          return true;
        }
        return false;
      } catch (SQLException ex) {
        Database.rollbackQuietly(conn, ex);
        throw new PhonebookException("Failed soft-deleting contact id=" + id, ex);
      }
    } catch (SQLException ex) {
      throw new PhonebookException("Database error soft-deleting contact", ex);
    }
  }

  /** Restores the most recently soft-deleted contact, returning its restored snapshot. */
  public Optional<Contact> undoLastDelete() {
    while (!deletedUndoStack.isEmpty()) {
      long id = deletedUndoStack.pop();
      if (restoreDeleted(id)) {
        return findById(id);
      }
    }
    return Optional.empty();
  }

  /** Restores a specific soft-deleted contact by id cleanly. */
  public boolean restoreDeleted(long id) {
    final String sql = "UPDATE contacts SET deleted = 0, updated_at = ? WHERE id = ? AND deleted = 1";
    try (Connection conn = database.openConnection()) {
      conn.setAutoCommit(false);
      try (PreparedStatement stmt = conn.prepareStatement(sql)) {
        stmt.setString(1, clock.instant().toString());
        stmt.setLong(2, id);
        int updated = stmt.executeUpdate();
        conn.commit();
        return updated > 0;
      } catch (SQLException ex) {
        Database.rollbackQuietly(conn, ex);
        throw new PhonebookException("Failed restoring contact id=" + id, ex);
      }
    } catch (SQLException ex) {
      throw new PhonebookException("Database error restoring contact", ex);
    }
  }

  /** Finds clusters of active contacts that share identical normalized phone numbers. */
  public List<List<Contact>> findDuplicateClusters() {
    final String sql =
        """
        SELECT p.normalized, c.id
        FROM phones p
        JOIN contacts c ON c.id = p.contact_id
        WHERE c.deleted = 0
        GROUP BY p.normalized, c.id
        ORDER BY p.normalized ASC, c.id ASC
        """;
    try (Connection conn = database.openConnection();
        PreparedStatement stmt = conn.prepareStatement(sql);
        ResultSet rs = stmt.executeQuery()) {
      final Map<String, List<Long>> byPhone = new LinkedHashMap<>();
      while (rs.next()) {
        byPhone
            .computeIfAbsent(rs.getString("normalized"), ignored -> new ArrayList<>())
            .add(rs.getLong("id"));
      }
      final Set<String> seenClusterKeys = new LinkedHashSet<>();
      final List<List<Contact>> clusters = new ArrayList<>();
      for (List<Long> ids : byPhone.values()) {
        if (ids.size() >= 2) {
          String key = ids.toString();
          if (seenClusterKeys.add(key)) {
            List<Contact> members = new ArrayList<>(ids.size());
            for (Long id : ids) {
              findById(id).ifPresent(members::add);
            }
            if (members.size() >= 2) {
              clusters.add(List.copyOf(members));
            }
          }
        }
      }
      return List.copyOf(clusters);
    } catch (SQLException ex) {
      throw new PhonebookException("Failed detecting duplicate phone clusters", ex);
    }
  }

  /**
   * Merges {@code secondaryId} into {@code primaryId} inside ONE transaction, preserving all unique
   * phone numbers, emails, groups, favorite state, and missing metadata before removing secondary.
   */
  public Contact mergeContacts(long primaryId, long secondaryId) {
    if (primaryId == secondaryId) {
      throw new PhonebookException("Cannot merge a contact with itself: " + primaryId);
    }
    Contact primary =
        findById(primaryId)
            .orElseThrow(() -> new PhonebookException("Primary contact not found: " + primaryId));
    Contact secondary =
        findById(secondaryId)
            .orElseThrow(
                () -> new PhonebookException("Secondary contact not found: " + secondaryId));

    final Set<String> existingPhoneKeys = new LinkedHashSet<>();
    for (Contact.LabeledValue p : primary.phones()) {
      existingPhoneKeys.add(p.normalized());
    }
    final List<Contact.LabeledValue> newPhones = new ArrayList<>();
    for (Contact.LabeledValue p : secondary.phones()) {
      if (existingPhoneKeys.add(p.normalized())) {
        newPhones.add(p);
      }
    }

    final Set<String> existingEmails = new LinkedHashSet<>();
    for (Contact.LabeledValue e : primary.emails()) {
      existingEmails.add(e.value().toLowerCase(Locale.ROOT));
    }
    final List<Contact.LabeledValue> newEmails = new ArrayList<>();
    for (Contact.LabeledValue e : secondary.emails()) {
      if (existingEmails.add(e.value().toLowerCase(Locale.ROOT))) {
        newEmails.add(e);
      }
    }

    final Set<String> newGroups = new LinkedHashSet<>(secondary.groups());
    primary.groups().forEach(newGroups::remove);

    String mergedNickname =
        primary.nickname().isEmpty() ? secondary.nickname() : primary.nickname();
    String mergedCompany = primary.company().isEmpty() ? secondary.company() : primary.company();
    String mergedNote = mergeText(primary.note(), secondary.note());
    boolean mergedFavorite = primary.favorite() || secondary.favorite();
    String now = clock.instant().toString();

    final String updateSql =
        """
        UPDATE contacts
        SET nickname = ?, company = ?, note = ?, favorite = ?, updated_at = ?
        WHERE id = ?
        """;
    final String deleteSecondarySql = "DELETE FROM contacts WHERE id = ?";

    try (Connection conn = database.openConnection()) {
      conn.setAutoCommit(false);
      try {
        try (PreparedStatement upd = conn.prepareStatement(updateSql)) {
          upd.setString(1, mergedNickname);
          upd.setString(2, mergedCompany);
          upd.setString(3, mergedNote);
          upd.setInt(4, mergedFavorite ? 1 : 0);
          upd.setString(5, now);
          upd.setLong(6, primaryId);
          upd.executeUpdate();
        }
        insertChildren(
            conn,
            primaryId,
            new Contact.Draft(
                primary.fullName(),
                mergedNickname,
                mergedCompany,
                mergedNote,
                mergedFavorite,
                newPhones,
                newEmails,
                List.copyOf(newGroups)));
        try (PreparedStatement del = conn.prepareStatement(deleteSecondarySql)) {
          del.setLong(1, secondaryId);
          del.executeUpdate();
        }
        conn.commit();
        return findById(primaryId)
            .orElseThrow(() -> new PhonebookException("Merged contact disappeared: " + primaryId));
      } catch (SQLException ex) {
        Database.rollbackQuietly(conn, ex);
        throw new PhonebookException("Failed merging duplicate contacts", ex);
      }
    } catch (SQLException ex) {
      throw new PhonebookException("Database error while merging contacts", ex);
    }
  }

  /** Counts total active (non-deleted) contacts in the phonebook. */
  public int countActive() {
    final String sql = "SELECT COUNT(*) FROM contacts WHERE deleted = 0";
    try (Connection conn = database.openConnection();
        PreparedStatement stmt = conn.prepareStatement(sql);
        ResultSet rs = stmt.executeQuery()) {
      return rs.next() ? rs.getInt(1) : 0;
    } catch (SQLException ex) {
      throw new PhonebookException("Failed counting active contacts", ex);
    }
  }

  private long insertContactRow(Connection conn, Contact.Draft draft, String now)
      throws SQLException {
    try (PreparedStatement stmt =
        conn.prepareStatement(INSERT_CONTACT_SQL, Statement.RETURN_GENERATED_KEYS)) {
      stmt.setString(1, draft.fullName());
      stmt.setString(2, draft.nickname());
      stmt.setString(3, draft.company());
      stmt.setString(4, draft.note());
      stmt.setInt(5, draft.favorite() ? 1 : 0);
      stmt.setString(6, now);
      stmt.setString(7, now);
      stmt.executeUpdate();
      try (ResultSet keys = stmt.getGeneratedKeys()) {
        if (!keys.next()) {
          throw new PhonebookException("Missing generated id inserting contact");
        }
        return keys.getLong(1);
      }
    }
  }

  private void insertChildren(Connection conn, long contactId, Contact.Draft draft)
      throws SQLException {
    try (PreparedStatement phoneStmt = conn.prepareStatement(INSERT_PHONE_SQL)) {
      for (Contact.LabeledValue phone : draft.phones()) {
        String normalized =
            phone.normalized() == null || phone.normalized().isBlank()
                ? PhoneNormalizer.normalize(phone.value(), defaultCountryCode)
                : phone.normalized();
        phoneStmt.setLong(1, contactId);
        phoneStmt.setString(2, phone.label());
        phoneStmt.setString(3, phone.value());
        phoneStmt.setString(4, normalized);
        phoneStmt.executeUpdate();
      }
    }
    try (PreparedStatement emailStmt = conn.prepareStatement(INSERT_EMAIL_SQL)) {
      for (Contact.LabeledValue email : draft.emails()) {
        emailStmt.setLong(1, contactId);
        emailStmt.setString(2, email.label());
        emailStmt.setString(3, email.value());
        emailStmt.executeUpdate();
      }
    }
    try (PreparedStatement upsertGroup = conn.prepareStatement(UPSERT_GROUP_SQL);
        PreparedStatement selectGroup = conn.prepareStatement(SELECT_GROUP_ID_SQL);
        PreparedStatement linkGroup = conn.prepareStatement(LINK_GROUP_SQL)) {
      for (String group : draft.groups()) {
        String trimmed = group.trim();
        if (!trimmed.isEmpty()) {
          upsertGroup.setString(1, trimmed);
          upsertGroup.executeUpdate();
          selectGroup.setString(1, trimmed);
          try (ResultSet rs = selectGroup.executeQuery()) {
            if (rs.next()) {
              linkGroup.setLong(1, contactId);
              linkGroup.setLong(2, rs.getLong(1));
              linkGroup.executeUpdate();
            }
          }
        }
      }
    }
  }

  private List<Contact> executeContactQuery(Connection conn, PreparedStatement stmt)
      throws SQLException {
    final List<Contact> contacts = new ArrayList<>();
    try (ResultSet rs = stmt.executeQuery()) {
      while (rs.next()) {
        contacts.add(hydrateRow(conn, rs));
      }
    }
    return List.copyOf(contacts);
  }

  private Contact hydrateRow(Connection conn, ResultSet rs) throws SQLException {
    long id = rs.getLong("id");
    String fullName = rs.getString("full_name");
    String nickname = rs.getString("nickname");
    String company = rs.getString("company");
    String note = rs.getString("note");
    boolean favorite = rs.getInt("favorite") == 1;
    boolean deleted = rs.getInt("deleted") == 1;
    Instant createdAt = Instant.parse(rs.getString("created_at"));
    String updatedRaw = rs.getString("updated_at");
    Instant updatedAt =
        updatedRaw == null || updatedRaw.isBlank() ? createdAt : Instant.parse(updatedRaw);
    List<Contact.LabeledValue> phones = loadPhones(conn, id);
    List<Contact.LabeledValue> emails = loadEmails(conn, id);
    List<String> groups = loadGroups(conn, id);
    return new Contact(
        id, fullName, nickname, company, note, favorite, deleted, createdAt, updatedAt, phones,
        emails, groups);
  }

  private static List<Contact.LabeledValue> loadPhones(Connection conn, long contactId)
      throws SQLException {
    final String sql = "SELECT label, number, normalized FROM phones WHERE contact_id = ? ORDER BY id";
    final List<Contact.LabeledValue> out = new ArrayList<>();
    try (PreparedStatement stmt = conn.prepareStatement(sql)) {
      stmt.setLong(1, contactId);
      try (ResultSet rs = stmt.executeQuery()) {
        while (rs.next()) {
          out.add(
              new Contact.LabeledValue(
                  rs.getString("label"), rs.getString("number"), rs.getString("normalized")));
        }
      }
    }
    return out;
  }

  private static List<Contact.LabeledValue> loadEmails(Connection conn, long contactId)
      throws SQLException {
    final String sql = "SELECT label, email FROM emails WHERE contact_id = ? ORDER BY id";
    final List<Contact.LabeledValue> out = new ArrayList<>();
    try (PreparedStatement stmt = conn.prepareStatement(sql)) {
      stmt.setLong(1, contactId);
      try (ResultSet rs = stmt.executeQuery()) {
        while (rs.next()) {
          String email = rs.getString("email");
          out.add(
              new Contact.LabeledValue(
                  rs.getString("label"), email, email.toLowerCase(Locale.ROOT)));
        }
      }
    }
    return out;
  }

  private static List<String> loadGroups(Connection conn, long contactId) throws SQLException {
    final String sql =
        """
        SELECT g.name
        FROM groups g
        JOIN contact_groups cg ON cg.group_id = g.id
        WHERE cg.contact_id = ?
        ORDER BY LOWER(g.name)
        """;
    final List<String> out = new ArrayList<>();
    try (PreparedStatement stmt = conn.prepareStatement(sql)) {
      stmt.setLong(1, contactId);
      try (ResultSet rs = stmt.executeQuery()) {
        while (rs.next()) {
          out.add(rs.getString("name"));
        }
      }
    }
    return out;
  }

  private static String mergeText(String primary, String secondary) {
    if (primary.isEmpty()) {
      return secondary;
    }
    if (secondary.isEmpty() || primary.equals(secondary)) {
      return primary;
    }
    return primary + "\n" + secondary;
  }

  private static String escapeLike(String raw) {
    return raw.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
  }
}
