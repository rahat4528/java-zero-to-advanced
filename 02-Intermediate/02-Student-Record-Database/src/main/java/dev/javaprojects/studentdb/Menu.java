package dev.javaprojects.studentdb;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Scanner;

/** Console menu controller handling interactive CRUD, enrollment, transcript, and CSV commands. */
public final class Menu {
  private final StudentRepository students;
  private final CourseRepository courses;
  private final EnrollmentRepository enrollments;
  private final GradeService gradeService;

  /** Creates a console menu wired to domain repositories and grade service. */
  public Menu(
      StudentRepository students,
      CourseRepository courses,
      EnrollmentRepository enrollments,
      GradeService gradeService) {
    this.students = Objects.requireNonNull(students, "students must not be null");
    this.courses = Objects.requireNonNull(courses, "courses must not be null");
    this.enrollments = Objects.requireNonNull(enrollments, "enrollments must not be null");
    this.gradeService = Objects.requireNonNull(gradeService, "gradeService must not be null");
  }

  /** Runs the interactive CLI menu reading line-based input from {@code scanner}. */
  public void run(Scanner scanner) {
    Objects.requireNonNull(scanner, "scanner must not be null");
    System.out.println("=== Student Record Database (SQLite) ===");
    boolean active = true;
    while (active) {
      printOptions();
      if (!scanner.hasNextLine()) {
        break;
      }
      String choice = scanner.nextLine().trim();
      try {
        switch (choice) {
          case "1" -> addStudent(scanner);
          case "2" -> listStudents();
          case "3" -> updateOrDeleteStudent(scanner);
          case "4" -> searchStudents(scanner);
          case "5" -> addOrListCourse(scanner);
          case "6" -> enrollStudent(scanner);
          case "7" -> printTranscript(scanner);
          case "8" -> printTopN(scanner);
          case "9" -> handleCsv(scanner);
          case "0", "exit", "quit" -> active = false;
          default -> System.out.println("Unknown option. Enter 0-9.");
        }
      } catch (StudentDbException | IOException | NumberFormatException ex) {
        System.out.println("Error: " + ex.getMessage());
      }
    }
    System.out.println("Goodbye.");
  }

  private void printOptions() {
    System.out.println(
        """

        1. Add Student           2. List Students (Sorted)   3. Edit/Delete Student
        4. Search Students       5. Courses (Add / List)     6. Enroll & Record Marks
        7. Student Transcript    8. Top-N by CGPA            9. CSV Import / Export
        0. Exit
        """);
    System.out.print("Choose option: ");
  }

  private void addStudent(Scanner scanner) {
    String roll = prompt(scanner, "Roll: ");
    String name = prompt(scanner, "Name: ");
    String email = prompt(scanner, "Email: ");
    String dept = prompt(scanner, "Department: ");
    int year = Integer.parseInt(prompt(scanner, "Enrolled year: "));
    Student saved = students.create(roll, name, email, dept, year);
    System.out.println("Saved student #" + saved.id() + ": " + saved.roll() + " - " + saved.name());
  }

  private void listStudents() {
    List<Student> all = students.listSorted(StudentRepository.SortField.ROLL, true);
    if (all.isEmpty()) {
      System.out.println("No students on record.");
      return;
    }
    System.out.printf(
        Locale.ROOT, "%-4s %-10s %-22s %-24s %-8s %s%n", "ID", "ROLL", "NAME", "EMAIL", "DEPT",
        "YEAR");
    for (Student s : all) {
      System.out.printf(
          Locale.ROOT,
          "%-4d %-10s %-22s %-24s %-8s %d%n",
          s.id(),
          s.roll(),
          s.name(),
          s.email(),
          s.dept(),
          s.enrolledYear());
    }
  }

  private void updateOrDeleteStudent(Scanner scanner) {
    String roll = prompt(scanner, "Target student roll: ");
    Student existing =
        students
            .findByRoll(roll)
            .orElseThrow(() -> new StudentDbException("Unknown student roll: " + roll));
    String action = prompt(scanner, "Action (u=update, d=delete): ").toLowerCase(Locale.ROOT);
    if ("d".equals(action)) {
      students.deleteById(existing.id());
      System.out.println("Deleted student " + roll + " (and cascaded enrollments).");
    } else if ("u".equals(action)) {
      String name = prompt(scanner, "New name: ");
      String email = prompt(scanner, "New email: ");
      String dept = prompt(scanner, "New department: ");
      int year = Integer.parseInt(prompt(scanner, "New enrolled year: "));
      students.update(existing.id(), roll, name, email, dept, year);
      System.out.println("Updated student " + roll);
    } else {
      System.out.println("Canceled.");
    }
  }

  private void searchStudents(Scanner scanner) {
    String q = prompt(scanner, "Search keyword: ");
    List<Student> matches = students.search(q);
    if (matches.isEmpty()) {
      System.out.println("No matching students.");
      return;
    }
    for (Student s : matches) {
      System.out.printf(
          Locale.ROOT,
          "#%d | %s | %s | %s (%d)%n",
          s.id(),
          s.roll(),
          s.name(),
          s.dept(),
          s.enrolledYear());
    }
  }

  private void addOrListCourse(Scanner scanner) {
    String sub = prompt(scanner, "Course action (a=add, l=list): ").toLowerCase(Locale.ROOT);
    if ("a".equals(sub)) {
      String code = prompt(scanner, "Course code: ");
      String title = prompt(scanner, "Course title: ");
      double credits = Double.parseDouble(prompt(scanner, "Credits: "));
      Course c = courses.create(code, title, credits);
      System.out.println("Saved course #" + c.id() + ": " + c.code());
    } else {
      List<Course> all = courses.listAll();
      if (all.isEmpty()) {
        System.out.println("No courses on record.");
        return;
      }
      for (Course c : all) {
        System.out.printf(
            Locale.ROOT,
            "#%d | %-8s | %-30s | %.1f cr%n",
            c.id(),
            c.code(),
            c.title(),
            c.credits());
      }
    }
  }

  private void enrollStudent(Scanner scanner) {
    String roll = prompt(scanner, "Student roll: ");
    Student student =
        students
            .findByRoll(roll)
            .orElseThrow(() -> new StudentDbException("Unknown student roll: " + roll));
    String code = prompt(scanner, "Course code: ");
    Course course =
        courses
            .findByCode(code)
            .orElseThrow(() -> new StudentDbException("Unknown course code: " + code));
    String semester = prompt(scanner, "Semester (e.g. 2026-Spring): ");
    double marks = Double.parseDouble(prompt(scanner, "Marks (0-100): "));
    Enrollment saved = enrollments.enroll(student.id(), course.id(), semester, marks);
    System.out.println("Recorded enrollment #" + saved.id());
  }

  private void printTranscript(Scanner scanner) {
    String roll = prompt(scanner, "Student roll: ");
    Transcript t = gradeService.generateTranscriptByRoll(roll);
    System.out.printf(
        Locale.ROOT,
        "%nTranscript for %s (%s, %s)%n",
        t.student().name(),
        t.student().roll(),
        t.student().dept());
    System.out.printf(
        Locale.ROOT,
        "%-12s %-10s %-26s %-7s %-7s %-6s %s%n",
        "SEMESTER",
        "CODE",
        "TITLE",
        "CREDITS",
        "MARKS",
        "GRADE",
        "POINTS");
    for (Transcript.Entry e : t.entries()) {
      System.out.printf(
          Locale.ROOT,
          "%-12s %-10s %-26s %-7.1f %-7.2f %-6s %.2f%n",
          e.semester(),
          e.courseCode(),
          e.courseTitle(),
          e.credits(),
          e.marks(),
          e.letterGrade(),
          e.gradePoint());
    }
    for (Map.Entry<String, Double> sem : t.semesterGpas().entrySet()) {
      System.out.printf(Locale.ROOT, "Semester %s GPA: %.2f%n", sem.getKey(), sem.getValue());
    }
    System.out.printf(
        Locale.ROOT, "Total Credits: %.1f | CGPA: %.2f%n", t.totalCredits(), t.cgpa());
  }

  private void printTopN(Scanner scanner) {
    int n = Integer.parseInt(prompt(scanner, "How many top students (N): "));
    List<GradeService.RankedStudent> top = gradeService.topStudentsByCgpa(n);
    int rank = 1;
    for (GradeService.RankedStudent r : top) {
      System.out.printf(
          Locale.ROOT,
          "#%d | %-10s | %-22s | Credits: %.1f | CGPA: %.2f%n",
          rank++,
          r.student().roll(),
          r.student().name(),
          r.totalCredits(),
          r.cgpa());
    }
  }

  private void handleCsv(Scanner scanner) throws IOException {
    String op = prompt(scanner, "CSV (i=import, e=export): ").toLowerCase(Locale.ROOT);
    Path path = Path.of(prompt(scanner, "CSV file path: "));
    if ("i".equals(op)) {
      GradeService.CsvImportResult res = gradeService.importStudentsCsv(path);
      System.out.println("Imported students: " + res.importedCount());
      for (String err : res.errors()) {
        System.out.println("  Warning: " + err);
      }
    } else if ("e".equals(op)) {
      int exported = gradeService.exportStudentsCsv(path);
      System.out.println("Exported " + exported + " students to " + path);
    } else {
      System.out.println("Unknown CSV option.");
    }
  }

  private static String prompt(Scanner scanner, String label) {
    System.out.print(label);
    return scanner.hasNextLine() ? scanner.nextLine().trim() : "";
  }
}
