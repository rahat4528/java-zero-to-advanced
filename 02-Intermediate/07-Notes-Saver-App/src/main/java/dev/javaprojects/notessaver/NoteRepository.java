package dev.javaprojects.notessaver;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * SQLite note repository supporting CRUD, soft-delete trash/restore, pinned sorting, FTS5 search
 * with escaped {@code LIKE} fallback on special characters, schema versioning, and full DB backup.
 */
public final class NoteRepository implements AutoCloseable {
  private final String jdbcUrl;
  private final boolean inMemory;
  private final Clock clock;
  private final Connection anchorConnection;
  private final boolean fts5Enabled;

  @FunctionalInterface
  private interface SqlTransaction<T> {
    T run(Connection conn) throws SQLException;
  }

  private NoteRepository(String jdbcUrl, boolean inMemory, Clock clock) throws SQLException {
    this.jdbcUrl = Objects.requireNonNull(jdbcUrl, "jdbcUrl must not be null");
    this.inMemory = inMemory;
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.anchorConnection = inMemory ? openRawConnection() : null;
    this.fts5Enabled = initializeSchema();
  }

  /** Opens or creates a file-backed SQLite note store at {@code dbPath}. */
  public static NoteRepository openFile(Path dbPath, Clock clock) {
    Objects.requireNonNull(dbPath, "dbPath must not be null");
    try {
      Path abs = dbPath.toAbsolutePath().normalize();
      Path parent = abs.getParent();
      if (parent != null) {
        Files.createDirectories(parent);
      }
      return new NoteRepository("jdbc:sqlite:" + abs, false, clock);
    } catch (IOException | SQLException ex) {
      throw new NotesException("Failed opening notes database: " + dbPath, ex);
    }
  }

  /** Opens an isolated shared-cache in-memory SQLite store for unit tests. */
  public static NoteRepository openInMemory(Clock clock) {
    String url =
        "jdbc:sqlite:file:notes_"
            + UUID.randomUUID().toString().replace("-", "")
            + "?mode=memory&cache=shared";
    try {
      return new NoteRepository(url, true, clock);
    } catch (SQLException ex) {
      throw new NotesException("Failed opening in-memory notes database", ex);
    }
  }

  /** Returns {@code true} if SQLite compiled with FTS5 full-text search support. */
  public boolean isFts5Enabled() {
    return fts5Enabled;
  }

  /** Creates a new note and indexes it for full-text search. */
  public Note create(String title, String body, String rawTags, boolean pinned) {
    List<String> parsedTags = TagParser.parse(rawTags);
    String tagsCsv = TagParser.join(parsedTags);
    Instant now = clock.instant();
    Note check = new Note(0L, title, body, parsedTags, pinned, false, now, now);

    return inTransaction(
        conn -> {
          long id;
          try (PreparedStatement ps =
              conn.prepareStatement(
                  """
                  INSERT INTO notes
                    (title, body, tags_csv, pinned, trashed, created_at_utc, updated_at_utc)
                  VALUES (?, ?, ?, ?, 0, ?, ?)
                  """,
                  Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, check.title());
            ps.setString(2, check.body());
            ps.setString(3, tagsCsv);
            ps.setInt(4, check.pinned() ? 1 : 0);
            ps.setString(5, now.toString());
            ps.setString(6, now.toString());
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
              if (!keys.next()) {
                throw new NotesException("Failed retrieving generated note id");
              }
              id = keys.getLong(1);
            }
          }
          syncFtsInsert(conn, id, check.title(), check.body(), tagsCsv);
          return findByIdInConn(conn, id)
              .orElseThrow(() -> new NotesException("Created note missing: #" + id));
        });
  }

  /** Updates title, body, normalized tags, and pin status for an existing note. */
  public Note update(long id, String title, String body, String rawTags, boolean pinned) {
    List<String> parsedTags = TagParser.parse(rawTags);
    String tagsCsv = TagParser.join(parsedTags);
    Instant now = clock.instant();
    Note check = new Note(id, title, body, parsedTags, pinned, false, now, now);

    return inTransaction(
        conn -> {
          if (findByIdInConn(conn, id).isEmpty()) {
            throw new NotesException("Note not found: #" + id);
          }
          try (PreparedStatement ps =
              conn.prepareStatement(
                  """
                  UPDATE notes
                  SET title = ?, body = ?, tags_csv = ?, pinned = ?, updated_at_utc = ?
                  WHERE id = ?
                  """)) {
            ps.setString(1, check.title());
            ps.setString(2, check.body());
            ps.setString(3, tagsCsv);
            ps.setInt(4, check.pinned() ? 1 : 0);
            ps.setString(5, now.toString());
            ps.setLong(6, id);
            ps.executeUpdate();
          }
          syncFtsDelete(conn, id);
          syncFtsInsert(conn, id, check.title(), check.body(), tagsCsv);
          return findByIdInConn(conn, id)
              .orElseThrow(() -> new NotesException("Updated note missing: #" + id));
        });
  }

  /** Moves an active note to trash cleanly. */
  public Note moveToTrash(long id) {
    return setTrashState(id, true);
  }

  /** Restores a trashed note back to the active list. */
  public Note restoreFromTrash(long id) {
    return setTrashState(id, false);
  }

  /** Permanently deletes a note row from SQLite and FTS index. */
  public boolean purge(long id) {
    return inTransaction(
        conn -> {
          syncFtsDelete(conn, id);
          try (PreparedStatement ps = conn.prepareStatement("DELETE FROM notes WHERE id = ?")) {
            ps.setLong(1, id);
            return ps.executeUpdate() > 0;
          }
        });
  }

  /** Finds a note by id across active and trashed entries. */
  public Optional<Note> findById(long id) {
    try (Connection conn = openRawConnection()) {
      return findByIdInConn(conn, id);
    } catch (SQLException ex) {
      throw new NotesException("Failed reading note #" + id, ex);
    }
  }

  /** Lists active or trashed notes sorted by pinned first, then most recently modified. */
  public List<Note> listNotes(boolean trashed) {
    String sql =
        """
        SELECT id, title, body, tags_csv, pinned, trashed, created_at_utc, updated_at_utc
        FROM notes
        WHERE trashed = ?
        ORDER BY pinned DESC, updated_at_utc DESC, id DESC
        """;
    try (Connection conn = openRawConnection();
        PreparedStatement ps = conn.prepareStatement(sql)) {
      ps.setInt(1, trashed ? 1 : 0);
      try (ResultSet rs = ps.executeQuery()) {
        List<Note> list = new ArrayList<>();
        while (rs.next()) {
          list.add(mapRow(rs));
        }
        return List.copyOf(list);
      }
    } catch (SQLException ex) {
      throw new NotesException("Failed listing notes", ex);
    }
  }

  /**
   * Searches active or trashed notes across {@code title}, {@code body}, and {@code tags}. Uses
   * FTS5 for plain alphanumeric word tokens when available, and safely falls back to escaped SQL
   * {@code LIKE} for special characters ({@code %}, {@code _}, quotes, symbols) or non-FTS builds.
   */
  public List<Note> search(String query, boolean trashed) {
    if (query == null || query.isBlank()) {
      return listNotes(trashed);
    }
    String clean = query.trim();
    if (fts5Enabled && isSimpleFtsTokenQuery(clean)) {
      return searchFts5(clean, trashed);
    }
    return searchLike(clean, trashed);
  }

  /** Creates a consistent SQLite backup file at {@code backupPath}. */
  public void backupTo(Path backupPath) {
    Objects.requireNonNull(backupPath, "backupPath must not be null");
    Path abs = backupPath.toAbsolutePath().normalize();
    try {
      Files.deleteIfExists(abs);
    } catch (IOException ex) {
      throw new NotesException("Cannot replace existing backup path: " + abs, ex);
    }

    List<Note> active = listNotes(false);
    List<Note> trashed = listNotes(true);
    try (NoteRepository target = openFile(abs, clock)) {
      target.inTransaction(
          conn -> {
            for (Note n : active) {
              insertExactCopy(conn, target.fts5Enabled, n);
            }
            for (Note n : trashed) {
              insertExactCopy(conn, target.fts5Enabled, n);
            }
            return null;
          });
    }
  }

  @Override
  public void close() {
    if (anchorConnection != null) {
      try {
        anchorConnection.close();
      } catch (SQLException ex) {
        throw new NotesException("Failed closing in-memory database", ex);
      }
    }
  }

  private Note setTrashState(long id, boolean trashed) {
    Instant now = clock.instant();
    return inTransaction(
        conn -> {
          if (findByIdInConn(conn, id).isEmpty()) {
            throw new NotesException("Note not found: #" + id);
          }
          try (PreparedStatement ps =
              conn.prepareStatement(
                  "UPDATE notes SET trashed = ?, updated_at_utc = ? WHERE id = ?")) {
            ps.setInt(1, trashed ? 1 : 0);
            ps.setString(2, now.toString());
            ps.setLong(3, id);
            ps.executeUpdate();
          }
          return findByIdInConn(conn, id)
              .orElseThrow(() -> new NotesException("Failed reloading note #" + id));
        });
  }

  private List<Note> searchFts5(String query, boolean trashed) {
    String[] words = query.split("\\s+");
    StringBuilder matchExpr = new StringBuilder();
    for (int i = 0; i < words.length; i++) {
      if (i > 0) {
        matchExpr.append(' ');
      }
      matchExpr.append('"').append(words[i]).append("\"*");
    }
    String sql =
        """
        SELECT n.id, n.title, n.body, n.tags_csv, n.pinned, n.trashed,
               n.created_at_utc, n.updated_at_utc
        FROM notes n
        JOIN notes_fts f ON n.id = f.rowid
        WHERE notes_fts MATCH ? AND n.trashed = ?
        ORDER BY n.pinned DESC, n.updated_at_utc DESC, n.id DESC
        """;
    try (Connection conn = openRawConnection();
        PreparedStatement ps = conn.prepareStatement(sql)) {
      ps.setString(1, matchExpr.toString());
      ps.setInt(2, trashed ? 1 : 0);
      try (ResultSet rs = ps.executeQuery()) {
        List<Note> list = new ArrayList<>();
        while (rs.next()) {
          list.add(mapRow(rs));
        }
        return List.copyOf(list);
      }
    } catch (SQLException ex) {
      return searchLike(query, trashed);
    }
  }

  private List<Note> searchLike(String query, boolean trashed) {
    String escaped =
        query.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    String pattern = "%" + escaped + "%";
    String sql =
        """
        SELECT id, title, body, tags_csv, pinned, trashed, created_at_utc, updated_at_utc
        FROM notes
        WHERE trashed = ?
          AND (title LIKE ? ESCAPE '\\'
               OR body LIKE ? ESCAPE '\\'
               OR tags_csv LIKE ? ESCAPE '\\')
        ORDER BY pinned DESC, updated_at_utc DESC, id DESC
        """;
    try (Connection conn = openRawConnection();
        PreparedStatement ps = conn.prepareStatement(sql)) {
      ps.setInt(1, trashed ? 1 : 0);
      ps.setString(2, pattern);
      ps.setString(3, pattern);
      ps.setString(4, pattern);
      try (ResultSet rs = ps.executeQuery()) {
        List<Note> list = new ArrayList<>();
        while (rs.next()) {
          list.add(mapRow(rs));
        }
        return List.copyOf(list);
      }
    } catch (SQLException ex) {
      throw new NotesException("Search query failed", ex);
    }
  }

  private static boolean isSimpleFtsTokenQuery(String text) {
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      if (!Character.isLetterOrDigit(c) && !Character.isWhitespace(c)) {
        return false;
      }
    }
    return true;
  }

  private boolean initializeSchema() throws SQLException {
    return inTransaction(
        conn -> {
          try (Statement stmt = conn.createStatement()) {
            stmt.execute(
                """
                CREATE TABLE IF NOT EXISTS notes (
                  id INTEGER PRIMARY KEY AUTOINCREMENT,
                  title TEXT NOT NULL,
                  body TEXT NOT NULL,
                  tags_csv TEXT NOT NULL DEFAULT '',
                  pinned INTEGER NOT NULL DEFAULT 0,
                  trashed INTEGER NOT NULL DEFAULT 0,
                  created_at_utc TEXT NOT NULL,
                  updated_at_utc TEXT NOT NULL
                )
                """);
            stmt.execute("PRAGMA user_version = 1");
          }
          try (Statement stmt = conn.createStatement()) {
            stmt.execute(
                """
                CREATE VIRTUAL TABLE IF NOT EXISTS notes_fts
                USING fts5(title, body, tags_csv, content='')
                """);
            return true;
          } catch (SQLException ex) {
            return false;
          }
        });
  }

  private void syncFtsInsert(
      Connection conn, long id, String title, String body, String tagsCsv) throws SQLException {
    if (!fts5Enabled) {
      return;
    }
    try (PreparedStatement ps =
        conn.prepareStatement(
            "INSERT INTO notes_fts (rowid, title, body, tags_csv) VALUES (?, ?, ?, ?)")) {
      ps.setLong(1, id);
      ps.setString(2, title);
      ps.setString(3, body);
      ps.setString(4, tagsCsv);
      ps.executeUpdate();
    }
  }

  private void syncFtsDelete(Connection conn, long id) throws SQLException {
    if (!fts5Enabled) {
      return;
    }
    try (PreparedStatement ps =
        conn.prepareStatement(
            "INSERT INTO notes_fts (notes_fts, rowid) VALUES ('delete', ?)")) {
      ps.setLong(1, id);
      ps.executeUpdate();
    } catch (SQLException ignored) {
      // Contentless FTS delete skips absent rows cleanly
    }
  }

  private static void insertExactCopy(Connection conn, boolean targetFts, Note n)
      throws SQLException {
    String tagsCsv = TagParser.join(n.tags());
    try (PreparedStatement ps =
        conn.prepareStatement(
            """
            INSERT INTO notes
              (id, title, body, tags_csv, pinned, trashed, created_at_utc, updated_at_utc)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            """)) {
      ps.setLong(1, n.id());
      ps.setString(2, n.title());
      ps.setString(3, n.body());
      ps.setString(4, tagsCsv);
      ps.setInt(5, n.pinned() ? 1 : 0);
      ps.setInt(6, n.trashed() ? 1 : 0);
      ps.setString(7, n.createdAtUtc().toString());
      ps.setString(8, n.updatedAtUtc().toString());
      ps.executeUpdate();
    }
    if (targetFts) {
      try (PreparedStatement fts =
          conn.prepareStatement(
              "INSERT INTO notes_fts (rowid, title, body, tags_csv) VALUES (?, ?, ?, ?)")) {
        fts.setLong(1, n.id());
        fts.setString(2, n.title());
        fts.setString(3, n.body());
        fts.setString(4, tagsCsv);
        fts.executeUpdate();
      }
    }
  }

  private Optional<Note> findByIdInConn(Connection conn, long id) throws SQLException {
    try (PreparedStatement ps =
        conn.prepareStatement(
            """
            SELECT id, title, body, tags_csv, pinned, trashed, created_at_utc, updated_at_utc
            FROM notes
            WHERE id = ?
            """)) {
      ps.setLong(1, id);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
      }
    }
  }

  private static Note mapRow(ResultSet rs) throws SQLException {
    return new Note(
        rs.getLong(1),
        rs.getString(2),
        rs.getString(3),
        TagParser.parse(rs.getString(4)),
        rs.getInt(5) == 1,
        rs.getInt(6) == 1,
        Instant.parse(rs.getString(7)),
        Instant.parse(rs.getString(8)));
  }

  private Connection openRawConnection() throws SQLException {
    Connection conn = DriverManager.getConnection(jdbcUrl);
    try (Statement stmt = conn.createStatement()) {
      stmt.execute("PRAGMA foreign_keys = ON");
      stmt.execute("PRAGMA busy_timeout = 5000");
      if (!inMemory) {
        stmt.execute("PRAGMA journal_mode = WAL");
      }
    }
    return conn;
  }

  private <T> T inTransaction(SqlTransaction<T> work) {
    try (Connection conn = openRawConnection()) {
      conn.setAutoCommit(false);
      try {
        T result = work.run(conn);
        conn.commit();
        return result;
      } catch (SQLException | RuntimeException ex) {
        try {
          conn.rollback();
        } catch (SQLException rbEx) {
          ex.addSuppressed(rbEx);
        }
        if (ex instanceof NotesException notesEx) {
          throw notesEx;
        }
        throw new NotesException("Notes DB transaction failed: " + ex.getMessage(), ex);
      } finally {
        try {
          conn.setAutoCommit(true);
        } catch (SQLException ignored) {
          // Closing connection
        }
      }
    } catch (SQLException ex) {
      throw new NotesException("Failed opening transactional connection", ex);
    }
  }
}
