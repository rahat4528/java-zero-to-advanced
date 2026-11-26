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

/** JDBC repository for {@code courses} using {@link PreparedStatement}. */
public final class CourseRepository {
  private final Database db;

  /** Creates a course repository backed by {@code db}. */
  public CourseRepository(Database db) {
    this.db = Objects.requireNonNull(db, "db must not be null");
  }

  /** Inserts a new course and returns it with its generated primary key. */
  public Course create(String code, String title, double credits) {
    requireNonBlank(code, "Course code");
    requireNonBlank(title, "Course title");
    if (!Double.isFinite(credits) || credits <= 0.0) {
      throw new StudentDbException("Credits must be positive");
    }
    return db.inTransaction(
        conn -> {
          try (PreparedStatement ps =
              conn.prepareStatement(
                  "INSERT INTO courses (code, title, credits) VALUES (?, ?, ?)",
                  Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, code.trim());
            ps.setString(2, title.trim());
            ps.setDouble(3, credits);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
              if (!keys.next()) {
                throw new StudentDbException("Failed to retrieve generated course id");
              }
              return new Course(keys.getLong(1), code.trim(), title.trim(), credits);
            }
          }
        });
  }

  /** Finds a course by primary key {@code id}. */
  public Optional<Course> findById(long id) {
    try (Connection conn = db.getConnection();
        PreparedStatement ps =
            conn.prepareStatement("SELECT id, code, title, credits FROM courses WHERE id = ?")) {
      ps.setLong(1, id);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
      }
    } catch (SQLException ex) {
      throw Database.translateSqlException(ex);
    }
  }

  /** Finds a course by unique {@code code}. */
  public Optional<Course> findByCode(String code) {
    requireNonBlank(code, "Course code");
    try (Connection conn = db.getConnection();
        PreparedStatement ps =
            conn.prepareStatement("SELECT id, code, title, credits FROM courses WHERE code = ?")) {
      ps.setString(1, code.trim());
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
      }
    } catch (SQLException ex) {
      throw Database.translateSqlException(ex);
    }
  }

  /** Updates a course's title and credits by {@code id}. */
  public Course update(long id, String code, String title, double credits) {
    requireNonBlank(code, "Course code");
    requireNonBlank(title, "Course title");
    if (!Double.isFinite(credits) || credits <= 0.0) {
      throw new StudentDbException("Credits must be positive");
    }
    return db.inTransaction(
        conn -> {
          try (PreparedStatement ps =
              conn.prepareStatement(
                  "UPDATE courses SET code = ?, title = ?, credits = ? WHERE id = ?")) {
            ps.setString(1, code.trim());
            ps.setString(2, title.trim());
            ps.setDouble(3, credits);
            ps.setLong(4, id);
            if (ps.executeUpdate() == 0) {
              throw new StudentDbException("Unknown course id: " + id);
            }
            return new Course(id, code.trim(), title.trim(), credits);
          }
        });
  }

  /** Deletes a course by {@code id} (blocked if active enrollments exist due to FK RESTRICT). */
  public boolean deleteById(long id) {
    return db.inTransaction(
        conn -> {
          try (PreparedStatement ps =
              conn.prepareStatement("DELETE FROM courses WHERE id = ?")) {
            ps.setLong(1, id);
            return ps.executeUpdate() > 0;
          }
        });
  }

  /** Lists all courses ordered by course code ascending. */
  public List<Course> listAll() {
    try (Connection conn = db.getConnection();
        PreparedStatement ps =
            conn.prepareStatement("SELECT id, code, title, credits FROM courses ORDER BY code ASC");
        ResultSet rs = ps.executeQuery()) {
      List<Course> result = new ArrayList<>();
      while (rs.next()) {
        result.add(mapRow(rs));
      }
      return result;
    } catch (SQLException ex) {
      throw Database.translateSqlException(ex);
    }
  }

  private static Course mapRow(ResultSet rs) throws SQLException {
    return new Course(
        rs.getLong("id"), rs.getString("code"), rs.getString("title"), rs.getDouble("credits"));
  }

  private static void requireNonBlank(String value, String label) {
    if (value == null || value.isBlank()) {
      throw new StudentDbException(label + " must not be blank");
    }
  }
}
