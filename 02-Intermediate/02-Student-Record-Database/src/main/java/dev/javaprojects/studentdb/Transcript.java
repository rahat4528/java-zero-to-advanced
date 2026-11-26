package dev.javaprojects.studentdb;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Immutable academic transcript summarizing enrollments, semester GPAs, and overall CGPA. */
public record Transcript(
    Student student,
    List<Entry> entries,
    Map<String, Double> semesterGpas,
    double totalCredits,
    double cgpa) {
  /** Validates defensive copies. */
  public Transcript {
    Objects.requireNonNull(student, "student must not be null");
    entries = List.copyOf(Objects.requireNonNull(entries, "entries must not be null"));
    semesterGpas =
        Map.copyOf(Objects.requireNonNull(semesterGpas, "semesterGpas must not be null"));
  }

  /** Single graded course entry inside a student transcript. */
  public record Entry(
      String courseCode,
      String courseTitle,
      double credits,
      String semester,
      double marks,
      String letterGrade,
      double gradePoint) {}
}
