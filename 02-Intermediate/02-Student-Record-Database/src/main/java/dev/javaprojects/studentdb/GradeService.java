package dev.javaprojects.studentdb;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Business logic layer computing transcripts, per-semester GPA, credit-weighted CGPA, Top-N
 * rankings, and validated student CSV import/export.
 */
public final class GradeService {
  private final Database db;
  private final StudentRepository students;
  private final EnrollmentRepository enrollments;

  /** Creates a grade service over the database and repositories. */
  public GradeService(
      Database db, StudentRepository students, EnrollmentRepository enrollments) {
    this.db = Objects.requireNonNull(db, "db must not be null");
    this.students = Objects.requireNonNull(students, "students must not be null");
    this.enrollments = Objects.requireNonNull(enrollments, "enrollments must not be null");
  }

  /** Ranked summary entry returned by {@link #topStudentsByCgpa(int)}. */
  public record RankedStudent(Student student, double totalCredits, double cgpa) {}

  /** Summary returned by {@link #importStudentsCsv(Path)}. */
  public record CsvImportResult(int importedCount, List<String> errors) {
    /** Defensively copies the error list. */
    public CsvImportResult {
      errors = List.copyOf(Objects.requireNonNull(errors, "errors must not be null"));
    }
  }

  /** Maps numeric marks (0–100) to standard letter grade. */
  public static String letterFor(double marks) {
    if (marks >= 80.0) {
      return "A+";
    }
    if (marks >= 75.0) {
      return "A";
    }
    if (marks >= 70.0) {
      return "A-";
    }
    if (marks >= 65.0) {
      return "B+";
    }
    if (marks >= 60.0) {
      return "B";
    }
    if (marks >= 55.0) {
      return "B-";
    }
    if (marks >= 50.0) {
      return "C+";
    }
    if (marks >= 45.0) {
      return "C";
    }
    if (marks >= 40.0) {
      return "D";
    }
    return "F";
  }

  /** Maps numeric marks (0–100) to 4.00-scale grade points. */
  public static double gradePointFor(double marks) {
    if (marks >= 80.0) {
      return 4.00;
    }
    if (marks >= 75.0) {
      return 3.75;
    }
    if (marks >= 70.0) {
      return 3.50;
    }
    if (marks >= 65.0) {
      return 3.25;
    }
    if (marks >= 60.0) {
      return 3.00;
    }
    if (marks >= 55.0) {
      return 2.75;
    }
    if (marks >= 50.0) {
      return 2.50;
    }
    if (marks >= 45.0) {
      return 2.25;
    }
    if (marks >= 40.0) {
      return 2.00;
    }
    return 0.00;
  }

  /** Builds a full transcript with per-semester GPA and credit-weighted CGPA for {@code roll}. */
  public Transcript generateTranscriptByRoll(String roll) {
    Student student =
        students
            .findByRoll(roll)
            .orElseThrow(() -> new StudentDbException("Unknown student roll: " + roll));
    List<EnrollmentRepository.EnrollmentView> rows = enrollments.findByStudent(student.id());

    List<Transcript.Entry> entries = new ArrayList<>();
    Map<String, List<Transcript.Entry>> bySemester = new LinkedHashMap<>();

    for (EnrollmentRepository.EnrollmentView row : rows) {
      double roundedMarks = roundTwoDecimals(row.marks());
      Transcript.Entry entry =
          new Transcript.Entry(
              row.courseCode(),
              row.courseTitle(),
              row.credits(),
              row.semester(),
              roundedMarks,
              letterFor(roundedMarks),
              gradePointFor(roundedMarks));
      entries.add(entry);
      bySemester.computeIfAbsent(row.semester(), k -> new ArrayList<>()).add(entry);
    }

    Map<String, Double> semesterGpas = new LinkedHashMap<>();
    for (Map.Entry<String, List<Transcript.Entry>> e : bySemester.entrySet()) {
      semesterGpas.put(e.getKey(), weightedGpa(e.getValue()));
    }

    double totalCredits = entries.stream().mapToDouble(Transcript.Entry::credits).sum();
    double cgpa = weightedGpa(entries);
    return new Transcript(student, entries, semesterGpas, totalCredits, cgpa);
  }

  /** Returns the top {@code limit} students ranked descending by credit-weighted CGPA. */
  public List<RankedStudent> topStudentsByCgpa(int limit) {
    if (limit <= 0) {
      throw new StudentDbException("Top-N limit must be positive");
    }
    List<Student> all = students.listSorted(StudentRepository.SortField.ROLL, true);
    List<RankedStudent> ranked = new ArrayList<>(all.size());
    for (Student s : all) {
      Transcript t = generateTranscriptByRoll(s.roll());
      ranked.add(new RankedStudent(s, t.totalCredits(), t.cgpa()));
    }
    ranked.sort(
        Comparator.comparingDouble(RankedStudent::cgpa)
            .reversed()
            .thenComparing(Comparator.comparingDouble(RankedStudent::totalCredits).reversed())
            .thenComparing(r -> r.student().roll()));
    return ranked.size() <= limit ? ranked : List.copyOf(ranked.subList(0, limit));
  }

  /** Exports all students sorted by roll into RFC-4180 CSV at {@code outputCsv}. */
  public int exportStudentsCsv(Path outputCsv) throws IOException {
    Objects.requireNonNull(outputCsv, "outputCsv must not be null");
    List<Student> list = students.listSorted(StudentRepository.SortField.ROLL, true);
    List<String> lines = new ArrayList<>(list.size() + 1);
    lines.add("roll,name,email,dept,enrolled_year");
    for (Student s : list) {
      lines.add(
          String.join(
              ",",
              CsvHelper.escape(s.roll()),
              CsvHelper.escape(s.name()),
              CsvHelper.escape(s.email()),
              CsvHelper.escape(s.dept()),
              Integer.toString(s.enrolledYear())));
    }
    Path parent = outputCsv.toAbsolutePath().normalize().getParent();
    if (parent != null) {
      Files.createDirectories(parent);
    }
    Files.write(outputCsv, lines, StandardCharsets.UTF_8);
    return list.size();
  }

  /**
   * Imports students from CSV ({@code roll,name,email,dept,enrolled_year}), inserting valid rows in
   * a transaction and reporting bad line numbers clearly in {@link CsvImportResult#errors()}.
   */
  public CsvImportResult importStudentsCsv(Path csvPath) throws IOException {
    Objects.requireNonNull(csvPath, "csvPath must not be null");
    if (!Files.exists(csvPath)) {
      throw new StudentDbException("CSV file does not exist: " + csvPath);
    }
    List<String> rawLines = Files.readAllLines(csvPath, StandardCharsets.UTF_8);
    final List<Student> valid = new ArrayList<>();
    final List<String> errors = new ArrayList<>();

    for (int i = 0; i < rawLines.size(); i++) {
      int lineNo = i + 1;
      String raw = rawLines.get(i).trim();
      if (raw.isEmpty() || raw.startsWith("#")) {
        continue;
      }
      if (lineNo == 1 && raw.toLowerCase(Locale.ROOT).startsWith("roll,name,")) {
        continue;
      }
      try {
        List<String> cols = CsvHelper.parseLine(raw);
        if (cols.size() != 5) {
          errors.add("Line " + lineNo + ": expected 5 columns, got " + cols.size());
          continue;
        }
        String roll = cols.get(0);
        String name = cols.get(1);
        String email = cols.get(2);
        String dept = cols.get(3);
        if (roll.isBlank() || name.isBlank() || email.isBlank() || dept.isBlank()) {
          errors.add("Line " + lineNo + ": blank required field");
          continue;
        }
        int year = Integer.parseInt(cols.get(4));
        if (year < 1900 || year > 2100) {
          errors.add("Line " + lineNo + ": enrolled_year out of range: " + year);
          continue;
        }
        valid.add(new Student(0L, roll, name, email, dept, year));
      } catch (NumberFormatException ex) {
        errors.add("Line " + lineNo + ": invalid year value");
      } catch (StudentDbException ex) {
        errors.add("Line " + lineNo + ": " + ex.getMessage());
      }
    }

    int inserted =
        db.inTransaction(
            conn -> {
              int count = 0;
              for (Student s : valid) {
                students.insertStudent(
                    conn, s.roll(), s.name(), s.email(), s.dept(), s.enrolledYear());
                count++;
              }
              return count;
            });
    return new CsvImportResult(inserted, errors);
  }

  private static double weightedGpa(List<Transcript.Entry> entries) {
    double weightedSum = 0.0;
    double creditSum = 0.0;
    for (Transcript.Entry entry : entries) {
      weightedSum += entry.gradePoint() * entry.credits();
      creditSum += entry.credits();
    }
    if (creditSum == 0.0) {
      return 0.0;
    }
    return roundTwoDecimals(weightedSum / creditSum);
  }

  private static double roundTwoDecimals(double value) {
    return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).doubleValue();
  }
}
