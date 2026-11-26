package dev.javaprojects.studentdb;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StudentDbTest {
  @Test
  void enforcesConstraintsCascadeDeleteAndLiteralSqlInjectionString() {
    try (Database db = Database.openInMemory()) {
      StudentRepository students = new StudentRepository(db);
      CourseRepository courses = new CourseRepository(db);
      EnrollmentRepository enrollments = new EnrollmentRepository(db);

      Student alice =
          students.create("CS-101", "Alex Mercer", "alex@example.com", "CSE", 2024);
      Course algo = courses.create("CSE201", "Algorithms", 3.0);

      // Duplicate roll rejected
      assertThrows(
          StudentDbException.class,
          () -> students.create("CS-101", "Duplicate", "d@example.com", "CSE", 2024));

      // FK violation rejected
      assertThrows(
          StudentDbException.class,
          () -> enrollments.enroll(99999L, algo.id(), "2026-Spring", 85.0));
      assertThrows(
          StudentDbException.class,
          () -> enrollments.enroll(alice.id(), 99999L, "2026-Spring", 85.0));

      enrollments.enroll(alice.id(), algo.id(), "2026-Spring", 88.0);
      assertEquals(1, enrollments.findByStudent(alice.id()).size());

      // SQL injection payload stored literally without altering table schema
      String payload = "'; DROP TABLE students;--";
      Student injected =
          students.create("CS-999", payload, "inj@example.com", "CSE", 2025);
      assertEquals(payload, students.findById(injected.id()).orElseThrow().name());
      assertEquals(2, students.listSorted(StudentRepository.SortField.ROLL, true).size());

      // Deleting student cascades to enrollments
      assertTrue(students.deleteById(alice.id()));
      assertFalse(students.findById(alice.id()).isPresent());
      assertTrue(enrollments.findByStudent(alice.id()).isEmpty());
    }
  }

  @Test
  void computesHandVerifiedSemesterGpaCgpaAndTopN() {
    try (Database db = Database.openInMemory()) {
      StudentRepository students = new StudentRepository(db);
      CourseRepository courses = new CourseRepository(db);
      EnrollmentRepository enrollments = new EnrollmentRepository(db);
      GradeService grades = new GradeService(db, students, enrollments);

      Student s1 = students.create("2024-01", "Riya Sen", "riya@example.com", "CSE", 2024);
      Student s2 = students.create("2024-02", "Nabil Khan", "nabil@example.com", "EEE", 2024);

      Course math = courses.create("MAT101", "Calculus", 3.0);
      Course cs = courses.create("CSE102", "Data Structures", 4.0);
      Course lab = courses.create("CSE103", "Systems Lab", 1.5);

      // s1: MAT101 82 (4.0 * 3.0 = 12.0), CSE102 68 (3.25 * 4.0 = 13.0) => Sem1 GPA = 25/7 = 3.57
      // Sem2: CSE103 76 (3.75 * 1.5 = 5.625) => CGPA = 30.625 / 8.5 = 3.6029 -> 3.60
      enrollments.enroll(s1.id(), math.id(), "S1", 82.0);
      enrollments.enroll(s1.id(), cs.id(), "S1", 68.0);
      enrollments.enroll(s1.id(), lab.id(), "S2", 76.0);

      // s2: MAT101 52 (2.50 * 3.0) => CGPA = 2.50
      enrollments.enroll(s2.id(), math.id(), "S1", 52.0);

      Transcript t = grades.generateTranscriptByRoll("2024-01");
      assertEquals(3.57, t.semesterGpas().get("S1"), 0.001);
      assertEquals(3.75, t.semesterGpas().get("S2"), 0.001);
      assertEquals(8.5, t.totalCredits(), 0.001);
      assertEquals(3.60, t.cgpa(), 0.001);

      List<GradeService.RankedStudent> top = grades.topStudentsByCgpa(1);
      assertEquals(1, top.size());
      assertEquals("2024-01", top.get(0).student().roll());

      // Search & update marks
      assertEquals(1, students.search("Nabil").size());
      enrollments.updateMarks(s2.id(), math.id(), "S1", 85.0);
      assertEquals(4.00, grades.generateTranscriptByRoll("2024-02").cgpa(), 0.001);
    }
  }

  @Test
  void migratesSchemaV1ToV2AndReportsCsvImportBadLineNumbers(@TempDir Path dir)
      throws IOException {
    try (Database db = Database.openInMemory(1)) {
      assertEquals(1, db.schemaVersion());
      db.migrateToLatest();
      assertEquals(2, db.schemaVersion());

      StudentRepository students = new StudentRepository(db);
      CourseRepository courses = new CourseRepository(db);
      EnrollmentRepository enrollments = new EnrollmentRepository(db);
      GradeService grades = new GradeService(db, students, enrollments);

      Path csv = dir.resolve("students.csv");
      String content =
          """
          roll,name,email,dept,enrolled_year
          CS-01,"Merza, Lara",lara@example.com,CSE,2024
          BAD-COLS,OnlyThree,cols
          CS-02,Tariq Aziz,tariq@example.com,EEE,not_a_year
          CS-03,Samira Roy,samira@example.com,ME,2025
          """;
      Files.writeString(csv, content, StandardCharsets.UTF_8);

      GradeService.CsvImportResult importRes = grades.importStudentsCsv(csv);
      assertEquals(2, importRes.importedCount());
      assertEquals(2, importRes.errors().size());
      assertTrue(importRes.errors().get(0).startsWith("Line 3:"));
      assertTrue(importRes.errors().get(1).startsWith("Line 4:"));

      Path exportCsv = dir.resolve("exported.csv");
      assertEquals(2, grades.exportStudentsCsv(exportCsv));
      String exportedText = Files.readString(exportCsv, StandardCharsets.UTF_8);
      assertTrue(exportedText.contains("\"Merza, Lara\""));
      assertEquals(0, courses.listAll().size());
    }
  }
}
