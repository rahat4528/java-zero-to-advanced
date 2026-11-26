package dev.javaprojects.studentdb;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Scanner;

/** Entry point for {@code 02-Student-Record-Database}. */
public final class Main {
  private static final System.Logger LOGGER = System.getLogger(Main.class.getName());

  private Main() {}

  /** Launches the SQLite student record CLI, accepting optional {@code --db <path>}. */
  public static void main(String[] args) {
    Path dbPath = Path.of("students.db");
    for (int i = 0; i < args.length; i++) {
      if ("--db".equals(args[i])) {
        if (i + 1 >= args.length) {
          System.err.println("Missing file path after --db");
          System.exit(1);
          return;
        }
        dbPath = Path.of(args[++i]);
      } else if ("--help".equals(args[i]) || "-h".equals(args[i])) {
        System.out.println("Usage: student-record-database [--db <sqlite-file>]");
        return;
      } else {
        System.err.println("Unknown argument: " + args[i]);
        System.exit(1);
        return;
      }
    }

    try (Database db = Database.openFile(dbPath);
        Scanner scanner = new Scanner(System.in, StandardCharsets.UTF_8)) {
      StudentRepository studentRepo = new StudentRepository(db);
      CourseRepository courseRepo = new CourseRepository(db);
      EnrollmentRepository enrollmentRepo = new EnrollmentRepository(db);
      GradeService gradeService = new GradeService(db, studentRepo, enrollmentRepo);
      new Menu(studentRepo, courseRepo, enrollmentRepo, gradeService).run(scanner);
    } catch (StudentDbException ex) {
      LOGGER.log(System.Logger.Level.ERROR, "Database session failed", ex);
      System.err.println("Fatal error: " + ex.getMessage());
      System.exit(1);
    }
  }
}
