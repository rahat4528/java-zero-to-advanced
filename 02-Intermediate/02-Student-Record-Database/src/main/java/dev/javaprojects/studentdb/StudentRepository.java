package dev.javaprojects.studentdb;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** JDBC repository for {@code students} using {@link PreparedStatement} and explicit SQL. */
public final class StudentRepository {
  /** Sort criteria supported for listing students. */
  public enum SortField {
    ROLL,
    NAME,
    DEPT,
    ENROLLED_YEAR
  }

  private final Database db;

  /** Creates a student repository backed by {@code db}. */
  public StudentRepository(Database db) {
    this.db = Objects.requireNonNull(db, "db must not be null");
  }

  /** Inserts a new student row and returns the persisted record with generated id. */
  public Student create(String roll, String name, String email, String dept, int enrolledYear) {
    requireNonBlank(roll, "Roll");
    requireNonBlank(name, "Name");
    requireNonBlank(email, "Email");
    requireNonBlank(dept, "Department");
    return db.inTransaction(
        conn ->
            insertStudent(
                conn, roll.trim(), name.trim(), email.trim(), dept.trim(), enrolledYear));
  }

  /** Package-accessible helper inserting using an active transaction connection. */
  Student insertStudent(
      Connection conn, String roll, String name, String email, String dept, int enrolledYear)
      throws SQLException {
    try (PreparedStatement ps =
        conn.prepareStatement(
            "INSERT INTO students (roll, name, email, dept, enrolled_year) VALUES (?, ?, ?, ?, ?)",
            Statement.RETURN_GENERATED_KEYS)) {
      ps.setString(1, roll);
      ps.setString(2, name);
      ps.setString(3, email);
      ps.setString(4, dept);
      ps.setInt(5, enrolledYear);
      ps.executeUpdate();
      try (ResultSet keys = ps.getGeneratedKeys()) {
        if (!keys.next()) {
          throw new StudentDbException("Failed to retrieve generated student id");
        }
        return new Student(keys.getLong(1), roll, name, email, dept, enrolledYear);
      }
    }
  }

  /** Finds a student by primary key {@code id}. */
  public Optional<Student> findById(long id) {
    try (Connection conn = db.getConnection();
        PreparedStatement ps =
            conn.prepareStatement(
                "SELECT id, roll, name, email, dept, enrolled_year FROM students WHERE id = ?")) {
      ps.setLong(1, id);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
      }
    } catch (SQLException ex) {
      throw Database.translateSqlException(ex);
    }
  }

  /** Finds a student by unique {@code roll}. */
  public Optional<Student> findByRoll(String roll) {
    requireNonBlank(roll, "Roll");
    try (Connection conn = db.getConnection();
        PreparedStatement ps =
            conn.prepareStatement(
                "SELECT id, roll, name, email, dept, enrolled_year FROM students WHERE roll = ?")) {
      ps.setString(1, roll.trim());
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
      }
    } catch (SQLException ex) {
      throw Database.translateSqlException(ex);
    }
  }

  /** Updates editable student fields for {@code id}. */
  public Student update(
      long id, String roll, String name, String email, String dept, int enrolledYear) {
    requireNonBlank(roll, "Roll");
    requireNonBlank(name, "Name");
    requireNonBlank(email, "Email");
    requireNonBlank(dept, "Department");
    return db.inTransaction(
        conn -> {
          try (PreparedStatement ps =
              conn.prepareStatement(
                  "UPDATE students SET roll = ?, name = ?, email = ?, dept = ?, enrolled_year = ?"
                      + " WHERE id = ?")) {
            ps.setString(1, roll.trim());
            ps.setString(2, name.trim());
            ps.setString(3, email.trim());
            ps.setString(4, dept.trim());
            ps.setInt(5, enrolledYear);
            ps.setLong(6, id);
            int rows = ps.executeUpdate();
            if (rows == 0) {
              throw new StudentDbException("Unknown student id: " + id);
            }
            return new Student(
                id, roll.trim(), name.trim(), email.trim(), dept.trim(), enrolledYear);
          }
        });
  }

  /** Deletes a student by {@code id} (cascades to {@code enrollments}). */
  public boolean deleteById(long id) {
    return db.inTransaction(
        conn -> {
          try (PreparedStatement ps =
              conn.prepareStatement("DELETE FROM students WHERE id = ?")) {
            ps.setLong(1, id);
            return ps.executeUpdate() > 0;
          }
        });
  }

  /** Searches students across roll, name, email, and dept using escaped LIKE patterns. */
  public List<Student> search(String query) {
    String clean = query == null ? "" : query.trim();
    String escaped =
        clean.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    String pattern = "%" + escaped + "%";
    try (Connection conn = db.getConnection();
        PreparedStatement ps =
            conn.prepareStatement(
                "SELECT id, roll, name, email, dept, enrolled_year FROM students"
                    + " WHERE roll LIKE ? ESCAPE '\\' OR name LIKE ? ESCAPE '\\'"
                    + " OR email LIKE ? ESCAPE '\\' OR dept LIKE ? ESCAPE '\\'"
                    + " ORDER BY id ASC")) {
      ps.setString(1, pattern);
      ps.setString(2, pattern);
      ps.setString(3, pattern);
      ps.setString(4, pattern);
      List<Student> result = new ArrayList<>();
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          result.add(mapRow(rs));
        }
      }
      return result;
    } catch (SQLException ex) {
      throw Database.translateSqlException(ex);
    }
  }

  /** Lists all students sorted by the requested field and direction. */
  public List<Student> listSorted(SortField field, boolean ascending) {
    Objects.requireNonNull(field, "field must not be null");
    try (Connection conn = db.getConnection();
        PreparedStatement ps = prepareSortedStatement(conn, field, ascending)) {
      List<Student> result = new ArrayList<>();
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          result.add(mapRow(rs));
        }
      }
      return result;
    } catch (SQLException ex) {
      throw Database.translateSqlException(ex);
    }
  }

  private static PreparedStatement prepareSortedStatement(
      Connection conn, SortField field, boolean ascending) throws SQLException {
    return switch (field) {
      case ROLL ->
          conn.prepareStatement(
              ascending
                  ? "SELECT id, roll, name, email, dept, enrolled_year FROM students"
                      + " ORDER BY roll ASC"
                  : "SELECT id, roll, name, email, dept, enrolled_year FROM students"
                      + " ORDER BY roll DESC");
      case NAME ->
          conn.prepareStatement(
              ascending
                  ? "SELECT id, roll, name, email, dept, enrolled_year FROM students"
                      + " ORDER BY name COLLATE NOCASE ASC"
                  : "SELECT id, roll, name, email, dept, enrolled_year FROM students"
                      + " ORDER BY name COLLATE NOCASE DESC");
      case DEPT ->
          conn.prepareStatement(
              ascending
                  ? "SELECT id, roll, name, email, dept, enrolled_year FROM students"
                      + " ORDER BY dept ASC, roll ASC"
                  : "SELECT id, roll, name, email, dept, enrolled_year FROM students"
                      + " ORDER BY dept DESC, roll ASC");
      case ENROLLED_YEAR ->
          conn.prepareStatement(
              ascending
                  ? "SELECT id, roll, name, email, dept, enrolled_year FROM students"
                      + " ORDER BY enrolled_year ASC, roll ASC"
                  : "SELECT id, roll, name, email, dept, enrolled_year FROM students"
                      + " ORDER BY enrolled_year DESC, roll ASC");
    };
  }

  private static Student mapRow(ResultSet rs) throws SQLException {
    return new Student(
        rs.getLong("id"),
        rs.getString("roll"),
        rs.getString("name"),
        rs.getString("email"),
        rs.getString("dept"),
        rs.getInt("enrolled_year"));
  }

  private static void requireNonBlank(String value, String label) {
    if (value == null || value.isBlank()) {
      throw new StudentDbException(label + " must not be blank");
    }
  }
}
