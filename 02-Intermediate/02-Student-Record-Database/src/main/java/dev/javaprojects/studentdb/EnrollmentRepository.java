package dev.javaprojects.studentdb;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** JDBC repository managing course enrollments and marks. */
public final class EnrollmentRepository {
  private final Database db;

  /** Joined projection pairing enrollment metadata with its course details. */
  public record EnrollmentView(
      long id,
      long studentId,
      long courseId,
      String courseCode,
      String courseTitle,
      double credits,
      String semester,
      double marks) {}

  /** Creates an enrollment repository backed by {@code db}. */
  public EnrollmentRepository(Database db) {
    this.db = Objects.requireNonNull(db, "db must not be null");
  }

  /** Enrolls a student in a course for {@code semester} with initial {@code marks} (0–100). */
  public Enrollment enroll(long studentId, long courseId, String semester, double marks) {
    if (semester == null || semester.isBlank()) {
      throw new StudentDbException("Semester must not be blank");
    }
    if (!Double.isFinite(marks) || marks < 0.0 || marks > 100.0) {
      throw new StudentDbException("Marks must be between 0 and 100");
    }
    String cleanSem = semester.trim();
    return db.inTransaction(
        conn -> {
          try (PreparedStatement ps =
              conn.prepareStatement(
                  "INSERT INTO enrollments (student_id, course_id, semester, marks)"
                      + " VALUES (?, ?, ?, ?)",
                  Statement.RETURN_GENERATED_KEYS)) {
            ps.setLong(1, studentId);
            ps.setLong(2, courseId);
            ps.setString(3, cleanSem);
            ps.setDouble(4, marks);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
              if (!keys.next()) {
                throw new StudentDbException("Failed to retrieve generated enrollment id");
              }
              return new Enrollment(keys.getLong(1), studentId, courseId, cleanSem, marks);
            }
          }
        });
  }

  /** Updates marks for an existing enrollment row. */
  public void updateMarks(long studentId, long courseId, String semester, double marks) {
    if (semester == null || semester.isBlank()) {
      throw new StudentDbException("Semester must not be blank");
    }
    if (!Double.isFinite(marks) || marks < 0.0 || marks > 100.0) {
      throw new StudentDbException("Marks must be between 0 and 100");
    }
    db.inTransaction(
        conn -> {
          try (PreparedStatement ps =
              conn.prepareStatement(
                  "UPDATE enrollments SET marks = ?"
                      + " WHERE student_id = ? AND course_id = ? AND semester = ?")) {
            ps.setDouble(1, marks);
            ps.setLong(2, studentId);
            ps.setLong(3, courseId);
            ps.setString(4, semester.trim());
            if (ps.executeUpdate() == 0) {
              throw new StudentDbException("Matching enrollment not found");
            }
            return null;
          }
        });
  }

  /** Returns joined enrollment + course rows for {@code studentId}. */
  public List<EnrollmentView> findByStudent(long studentId) {
    try (Connection conn = db.getConnection();
        PreparedStatement ps =
            conn.prepareStatement(
                "SELECT e.id, e.student_id, e.course_id, c.code, c.title, c.credits,"
                    + " e.semester, e.marks"
                    + " FROM enrollments e"
                    + " JOIN courses c ON c.id = e.course_id"
                    + " WHERE e.student_id = ?"
                    + " ORDER BY e.semester ASC, c.code ASC")) {
      ps.setLong(1, studentId);
      List<EnrollmentView> list = new ArrayList<>();
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          list.add(
              new EnrollmentView(
                  rs.getLong(1),
                  rs.getLong(2),
                  rs.getLong(3),
                  rs.getString(4),
                  rs.getString(5),
                  rs.getDouble(6),
                  rs.getString(7),
                  rs.getDouble(8)));
        }
      }
      return list;
    } catch (SQLException ex) {
      throw Database.translateSqlException(ex);
    }
  }

  /** Deletes an enrollment record by primary key {@code id}. */
  public boolean deleteById(long id) {
    return db.inTransaction(
        conn -> {
          try (PreparedStatement ps =
              conn.prepareStatement("DELETE FROM enrollments WHERE id = ?")) {
            ps.setLong(1, id);
            return ps.executeUpdate() > 0;
          }
        });
  }
}
