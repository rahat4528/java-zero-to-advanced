package dev.javaprojects.gradecalculator;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Pure calculation and report formatting service for student grades and credit-weighted GPA.
 */
public final class GradeCalculator {
  private static final BigDecimal HUNDRED = new BigDecimal("100");
  private static final BigDecimal PASS_THRESHOLD = new BigDecimal("40.00");

  /** Maximum supported subjects per report. */
  public static final int MAX_SUBJECTS = 20;

  private final GradeTable gradeTable;

  /** Creates a calculator backed by the default grade table. */
  public GradeCalculator() {
    this(GradeTable.defaultTable());
  }

  /** Creates a calculator backed by a custom grade table. */
  public GradeCalculator(GradeTable gradeTable) {
    this.gradeTable = Objects.requireNonNull(gradeTable, "gradeTable must not be null");
  }

  /**
   * Computes subject percentage rounded to 2 decimal places ({@link RoundingMode#HALF_UP}).
   */
  public static BigDecimal percentage(double marksObtained, double maxMarks) {
    if (!Double.isFinite(maxMarks) || maxMarks <= 0.0) {
      throw new InvalidGradeInputException("Maximum marks must be positive");
    }
    if (!Double.isFinite(marksObtained) || marksObtained < 0.0 || marksObtained > maxMarks) {
      throw new InvalidGradeInputException("Marks obtained must be between 0 and maxMarks");
    }
    BigDecimal obtained = BigDecimal.valueOf(marksObtained);
    BigDecimal max = BigDecimal.valueOf(maxMarks);
    return obtained.multiply(HUNDRED).divide(max, 2, RoundingMode.HALF_UP);
  }

  /** Looks up the matching grade rule for a rounded percentage. */
  public GradeRule letterFor(BigDecimal percentage) {
    return gradeTable.lookup(percentage);
  }

  /**
   * Computes the credit-weighted GPA rounded to 2 decimal places ({@link RoundingMode#HALF_UP}).
   */
  public BigDecimal gpa(List<Subject> subjects) {
    validateSubjects(subjects);
    BigDecimal weightedSum = BigDecimal.ZERO;
    BigDecimal totalCredits = BigDecimal.ZERO;
    for (Subject subject : subjects) {
      BigDecimal pct = percentage(subject.marksObtained(), subject.maxMarks());
      GradeRule rule = letterFor(pct);
      BigDecimal credit = BigDecimal.valueOf(subject.credit());
      weightedSum = weightedSum.add(rule.gradePoint().multiply(credit));
      totalCredits = totalCredits.add(credit);
    }
    return weightedSum.divide(totalCredits, 2, RoundingMode.HALF_UP);
  }

  /**
   * Returns {@code "FAIL"} if any subject scores below 40.00%, otherwise {@code "PASS"}.
   */
  public String overallResult(List<Subject> subjects) {
    validateSubjects(subjects);
    for (Subject subject : subjects) {
      BigDecimal pct = percentage(subject.marksObtained(), subject.maxMarks());
      if (pct.compareTo(PASS_THRESHOLD) < 0) {
        return "FAIL";
      }
    }
    return "PASS";
  }

  /** Evaluates all subjects and produces an immutable report summary. */
  public ReportSummary evaluate(String studentName, List<Subject> subjects) {
    Objects.requireNonNull(studentName, "studentName must not be null");
    String cleanName = studentName.trim();
    if (cleanName.isEmpty()) {
      throw new InvalidGradeInputException("Student name must not be blank");
    }
    validateSubjects(subjects);

    List<SubjectResult> results = new ArrayList<>(subjects.size());
    BigDecimal totalMarks = BigDecimal.ZERO;
    BigDecimal totalMax = BigDecimal.ZERO;
    for (Subject subject : subjects) {
      BigDecimal pct = percentage(subject.marksObtained(), subject.maxMarks());
      GradeRule rule = letterFor(pct);
      results.add(new SubjectResult(subject, pct, rule.letter(), rule.gradePoint()));
      totalMarks = totalMarks.add(BigDecimal.valueOf(subject.marksObtained()));
      totalMax = totalMax.add(BigDecimal.valueOf(subject.maxMarks()));
    }
    BigDecimal overallPct = totalMarks.multiply(HUNDRED).divide(totalMax, 2, RoundingMode.HALF_UP);
    BigDecimal weightedGpa = gpa(subjects);
    String verdict = overallResult(subjects);
    return new ReportSummary(
        cleanName,
        results,
        totalMarks.setScale(2, RoundingMode.HALF_UP),
        totalMax.setScale(2, RoundingMode.HALF_UP),
        overallPct,
        weightedGpa,
        verdict);
  }

  /** Formats a summary into an aligned plain-text grade report table. */
  public static String formatReport(ReportSummary summary) {
    Objects.requireNonNull(summary, "summary must not be null");
    StringBuilder sb = new StringBuilder();
    final String ruleLine = "=".repeat(76);
    final String dashLine = "-".repeat(76);
    sb.append(ruleLine).append('\n');
    sb.append("                           STUDENT GRADE REPORT\n");
    sb.append(ruleLine).append('\n');
    sb.append("Student Name: ").append(summary.studentName()).append('\n');
    sb.append(dashLine).append('\n');
    sb.append(
        String.format(
            Locale.ROOT,
            "%-22s %8s %8s %8s %9s %7s %7s%n",
            "Subject",
            "Marks",
            "Max",
            "Credit",
            "Pct(%)",
            "Grade",
            "Point"));
    sb.append(dashLine).append('\n');
    for (SubjectResult row : summary.subjectResults()) {
      Subject s = row.subject();
      String title = s.name().length() > 22 ? s.name().substring(0, 19) + "..." : s.name();
      sb.append(
          String.format(
              Locale.ROOT,
              "%-22s %8.2f %8.2f %8.2f %9.2f %7s %7.2f%n",
              title,
              s.marksObtained(),
              s.maxMarks(),
              s.credit(),
              row.percentage(),
              row.letter(),
              row.gradePoint()));
    }
    sb.append(dashLine).append('\n');
    sb.append(
        String.format(
            Locale.ROOT,
            "Total Marks Obtained : %.2f / %.2f%n",
            summary.totalMarks(),
            summary.totalMaxMarks()));
    sb.append(String.format(Locale.ROOT, "Overall Percentage   : %.2f%%%n",
        summary.overallPercentage()));
    sb.append(String.format(Locale.ROOT, "Weighted GPA         : %.2f / 4.00%n",
        summary.weightedGpa()));
    sb.append("Final Result         : ").append(summary.overallResult()).append('\n');
    sb.append(ruleLine).append('\n');
    return sb.toString();
  }

  /** Saves a formatted report to {@code report_<sanitizedName>.txt} inside {@code directory}. */
  public static Path saveReport(String studentName, String reportText, Path directory)
      throws IOException {
    Objects.requireNonNull(studentName, "studentName must not be null");
    Objects.requireNonNull(reportText, "reportText must not be null");
    Objects.requireNonNull(directory, "directory must not be null");
    String sanitized = sanitizeFileToken(studentName);
    Files.createDirectories(directory);
    Path target = directory.resolve("report_" + sanitized + ".txt").normalize();
    Files.writeString(target, reportText, StandardCharsets.UTF_8);
    return target;
  }

  static String sanitizeFileToken(String rawName) {
    String replaced = rawName.trim().replaceAll("[^A-Za-z0-9_-]+", "_");
    String collapsed = replaced.replaceAll("^_+|_+$", "");
    return collapsed.isEmpty() ? "student" : collapsed;
  }

  private static void validateSubjects(List<Subject> subjects) {
    Objects.requireNonNull(subjects, "subjects must not be null");
    if (subjects.isEmpty() || subjects.size() > MAX_SUBJECTS) {
      throw new InvalidGradeInputException(
          "Subject count must be between 1 and " + MAX_SUBJECTS);
    }
  }
}
