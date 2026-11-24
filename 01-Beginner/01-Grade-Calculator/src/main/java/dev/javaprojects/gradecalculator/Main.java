package dev.javaprojects.gradecalculator;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;

/** CLI entry point for the Grade Calculator application. */
public final class Main {
  private static final System.Logger LOGGER = System.getLogger(Main.class.getName());

  private Main() {}

  /** Runs the interactive grade calculator CLI. */
  public static void main(String[] args) {
    try (Scanner scanner = new Scanner(System.in, StandardCharsets.UTF_8)) {
      InputHelper input = new InputHelper(scanner, System.out);
      System.out.println("=== Student Grade Calculator ===");
      String studentName = input.readNonBlankLine("Enter student name: ");
      int count =
          input.readIntInRange(
              "Enter number of subjects (1-" + GradeCalculator.MAX_SUBJECTS + "): ",
              1,
              GradeCalculator.MAX_SUBJECTS);

      List<Subject> subjects = new ArrayList<>(count);
      for (int i = 1; i <= count; i++) {
        System.out.printf("%n--- Subject %d of %d ---%n", i, count);
        String subjectName = input.readNonBlankLine("Subject name: ");
        double maxMarks =
            input.readDoubleInRange(
                "Max marks [default 100]: ", 0.0, false, 1_000_000.0, 100.0);
        double obtained =
            input.readDoubleInRange(
                "Marks obtained (0-" + maxMarks + "): ", 0.0, true, maxMarks, null);
        double credit =
            input.readDoubleInRange("Credit [default 1]: ", 0.0, false, 100.0, 1.0);
        subjects.add(new Subject(subjectName, obtained, maxMarks, credit));
      }

      GradeCalculator calculator = new GradeCalculator();
      ReportSummary summary = calculator.evaluate(studentName, subjects);
      String formatted = GradeCalculator.formatReport(summary);
      System.out.println();
      System.out.print(formatted);

      if (input.readYesNo("Save report to file? (y/n): ")) {
        Path saved = GradeCalculator.saveReport(studentName, formatted, Path.of("."));
        System.out.println("Saved report to: " + saved.toAbsolutePath().normalize());
      }
    } catch (InvalidGradeInputException ex) {
      System.err.println("Input error: " + ex.getMessage());
      System.exit(1);
    } catch (IOException ex) {
      LOGGER.log(System.Logger.Level.ERROR, "Failed to write grade report", ex);
      System.err.println("Could not save report: " + ex.getMessage());
      System.exit(2);
    }
  }
}
