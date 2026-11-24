package dev.javaprojects.gradecalculator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Scanner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GradeCalculatorTest {
  private final GradeCalculator calculator = new GradeCalculator();

  @Test
  void gradeBoundariesAreEvaluatedAccurately() {
    assertEquals("F", calculator.letterFor(new BigDecimal("39.99")).letter());
    assertEquals("D", calculator.letterFor(new BigDecimal("40.00")).letter());
    assertEquals("B-", calculator.letterFor(new BigDecimal("59.99")).letter());
    assertEquals("B", calculator.letterFor(new BigDecimal("60.00")).letter());
    assertEquals("F", calculator.letterFor(new BigDecimal("0.00")).letter());
    assertEquals("A+", calculator.letterFor(new BigDecimal("100.00")).letter());
  }

  @Test
  void percentageRoundsHalfUpBeforeGradeLookup() {
    BigDecimal pct = GradeCalculator.percentage(19.998, 50.0);
    assertEquals(new BigDecimal("40.00"), pct);
    assertEquals("D", calculator.letterFor(pct).letter());

    BigDecimal justBelow = GradeCalculator.percentage(19.997, 50.0);
    assertEquals(new BigDecimal("39.99"), justBelow);
    assertEquals("F", calculator.letterFor(justBelow).letter());
  }

  @Test
  void maxFiftyAndSingleSubjectWorkCorrectly() {
    Subject math = new Subject("Math", 42.0, 50.0, 3.0);
    ReportSummary summary = calculator.evaluate("Amina Khan", List.of(math));
    assertEquals(new BigDecimal("84.00"), summary.subjectResults().get(0).percentage());
    assertEquals("A+", summary.subjectResults().get(0).letter());
    assertEquals(new BigDecimal("4.00"), summary.weightedGpa());
    assertEquals("PASS", summary.overallResult());
  }

  @Test
  void overallResultFailsWhenAnySubjectIsBelowFortyPercent() {
    List<Subject> subjects =
        List.of(
            new Subject("Algorithms", 95.0, 100.0, 4.0),
            new Subject("Physics", 90.0, 100.0, 4.0),
            new Subject("History", 39.99, 100.0, 1.0));
    ReportSummary summary = calculator.evaluate("Rafi Ahmed", subjects);
    assertTrue(summary.overallPercentage().compareTo(new BigDecimal("40.00")) > 0);
    assertEquals("FAIL", summary.overallResult());
  }

  @Test
  void allFailProducesZeroGpaAndFailResult() {
    List<Subject> subjects =
        List.of(
            new Subject("English", 10.0, 100.0, 2.0),
            new Subject("Biology", 35.0, 100.0, 3.0));
    ReportSummary summary = calculator.evaluate("Nadia Islam", subjects);
    assertEquals(new BigDecimal("0.00"), summary.weightedGpa());
    assertEquals("FAIL", summary.overallResult());
  }

  @Test
  void weightedGpaMatchesHandComputation() {
    // Math: 82/100 -> A+ (4.00) * 4 = 16.00
    // English: 68/100 -> B+ (3.25) * 2 = 6.50
    // Lab: 36/50 = 72% -> A- (3.50) * 1 = 3.50
    // Sum = 26.00 / 7 = 3.7142... -> 3.71
    List<Subject> subjects =
        List.of(
            new Subject("Math", 82.0, 100.0, 4.0),
            new Subject("English", 68.0, 100.0, 2.0),
            new Subject("Lab", 36.0, 50.0, 1.0));
    assertEquals(new BigDecimal("3.71"), calculator.gpa(subjects));
  }

  @Test
  void rejectsMarksExceedingMaxAndInvalidSubjects() {
    assertThrows(
        InvalidGradeInputException.class, () -> new Subject("Chem", 101.0, 100.0, 1.0));
    assertThrows(
        InvalidGradeInputException.class, () -> new Subject("Chem", -1.0, 100.0, 1.0));
    assertThrows(
        InvalidGradeInputException.class, () -> new Subject("Chem", 10.0, 0.0, 1.0));
    assertThrows(
        InvalidGradeInputException.class, () -> calculator.evaluate("Bob", List.of()));
  }

  @Test
  void inputHelperRejectsNonNumericAndOutOfRangeThenAcceptsValidInput() {
    String simulated = "abc\n0\n21\n2\n";
    Scanner scanner =
        new Scanner(new ByteArrayInputStream(simulated.getBytes(StandardCharsets.UTF_8)),
            StandardCharsets.UTF_8);
    ByteArrayOutputStream outBytes = new ByteArrayOutputStream();
    InputHelper helper = new InputHelper(scanner, new PrintStream(outBytes, true,
        StandardCharsets.UTF_8));

    int count = helper.readIntInRange("Subjects: ", 1, 20);
    assertEquals(2, count);
    String output = outBytes.toString(StandardCharsets.UTF_8);
    assertTrue(output.contains("Invalid whole number"));
    assertTrue(output.contains("between 1 and 20"));
  }

  @Test
  void inputHelperRejectsMarksGreaterThanMaxAndNonNumericDouble() {
    String simulated = "notanumber\n105\n85.5\n\n";
    Scanner scanner =
        new Scanner(new ByteArrayInputStream(simulated.getBytes(StandardCharsets.UTF_8)),
            StandardCharsets.UTF_8);
    ByteArrayOutputStream outBytes = new ByteArrayOutputStream();
    InputHelper helper = new InputHelper(scanner, new PrintStream(outBytes, true,
        StandardCharsets.UTF_8));

    double marks = helper.readDoubleInRange("Marks: ", 0.0, true, 100.0, null);
    double defaultCredit = helper.readDoubleInRange("Credit: ", 0.0, false, 100.0, 1.0);
    assertEquals(85.5, marks);
    assertEquals(1.0, defaultCredit);
    String output = outBytes.toString(StandardCharsets.UTF_8);
    assertTrue(output.contains("Invalid numeric input"));
    assertTrue(output.contains("between 0.00 and 100.00"));
    assertFalse(output.isEmpty());
  }

  @Test
  void savesFormattedReportSanitizingStudentName(@TempDir Path tempDir) throws IOException {
    ReportSummary summary =
        calculator.evaluate("../Alex Mercer", List.of(new Subject("Math", 90, 100, 3)));
    String text = GradeCalculator.formatReport(summary);
    Path saved = GradeCalculator.saveReport("../Alex Mercer", text, tempDir);
    assertEquals("report_Alex_Mercer.txt", saved.getFileName().toString());
    assertTrue(Files.readString(saved, StandardCharsets.UTF_8).contains("STUDENT GRADE REPORT"));
  }
}
