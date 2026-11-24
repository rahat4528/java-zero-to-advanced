package dev.javaprojects.gradecalculator;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/** Configurable lookup table mapping rounded percentages to letter grades and grade points. */
public final class GradeTable {
  private final List<GradeRule> rulesDescending;

  /** Creates a grade table from custom rules, sorted from highest minimum percentage to lowest. */
  public GradeTable(List<GradeRule> rules) {
    Objects.requireNonNull(rules, "rules must not be null");
    if (rules.isEmpty()) {
      throw new InvalidGradeInputException("Grade table must contain at least one rule");
    }
    List<GradeRule> sorted = new ArrayList<>(rules);
    sorted.sort(Comparator.comparing(GradeRule::minPercentage).reversed());
    if (sorted.get(sorted.size() - 1).minPercentage().compareTo(BigDecimal.ZERO) != 0) {
      throw new InvalidGradeInputException("Grade table must include a 0% fallback rule");
    }
    this.rulesDescending = List.copyOf(sorted);
  }

  /** Returns the standard 10-tier university grade scale. */
  public static GradeTable defaultTable() {
    return new GradeTable(
        List.of(
            new GradeRule(new BigDecimal("80.00"), "A+", new BigDecimal("4.00")),
            new GradeRule(new BigDecimal("75.00"), "A", new BigDecimal("3.75")),
            new GradeRule(new BigDecimal("70.00"), "A-", new BigDecimal("3.50")),
            new GradeRule(new BigDecimal("65.00"), "B+", new BigDecimal("3.25")),
            new GradeRule(new BigDecimal("60.00"), "B", new BigDecimal("3.00")),
            new GradeRule(new BigDecimal("55.00"), "B-", new BigDecimal("2.75")),
            new GradeRule(new BigDecimal("50.00"), "C+", new BigDecimal("2.50")),
            new GradeRule(new BigDecimal("45.00"), "C", new BigDecimal("2.25")),
            new GradeRule(new BigDecimal("40.00"), "D", new BigDecimal("2.00")),
            new GradeRule(new BigDecimal("0.00"), "F", new BigDecimal("0.00"))));
  }

  /** Returns an unmodifiable copy of the configured grade rules in descending order. */
  public List<GradeRule> rules() {
    return rulesDescending;
  }

  /** Finds the matching grade rule for a rounded percentage value. */
  public GradeRule lookup(BigDecimal percentage) {
    Objects.requireNonNull(percentage, "percentage must not be null");
    if (percentage.compareTo(BigDecimal.ZERO) < 0) {
      throw new InvalidGradeInputException("Percentage must not be negative");
    }
    for (GradeRule rule : rulesDescending) {
      if (percentage.compareTo(rule.minPercentage()) >= 0) {
        return rule;
      }
    }
    return rulesDescending.get(rulesDescending.size() - 1);
  }
}
