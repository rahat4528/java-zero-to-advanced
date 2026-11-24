package dev.javaprojects.billsplitter;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Bill splitting engine supporting equal, weighted, and itemized modes with deterministic
 * largest-remainder cent allocation.
 */
public final class Bill {
  /** Minimum supported people count. */
  public static final int MIN_PEOPLE = 1;

  /** Maximum supported people count. */
  public static final int MAX_PEOPLE = 50;

  private Bill() {}

  /** Computes tax, tip, and grand total from subtotal and percentage rates in [0, 100]. */
  public static Totals computeTotals(Money subtotal, BigDecimal taxPct, BigDecimal tipPct) {
    Objects.requireNonNull(subtotal, "subtotal must not be null");
    validatePercent(taxPct, "Tax");
    validatePercent(tipPct, "Tip");
    Money tax = subtotal.percentageOf(taxPct);
    Money tip = subtotal.percentageOf(tipPct);
    Money grandTotal = subtotal.plus(tax).plus(tip);
    return new Totals(subtotal, tax, tip, grandTotal);
  }

  /** Splits {@code total} equally across {@code peopleCount} using largest remainder. */
  public static List<Money> splitEqual(Money total, int peopleCount) {
    Objects.requireNonNull(total, "total must not be null");
    validatePeopleCount(peopleCount);
    if (total.cents() < 0) {
      throw new BillValidationException("Total cannot be negative");
    }
    long base = total.cents() / peopleCount;
    long remainder = total.cents() % peopleCount;
    List<Money> shares = new ArrayList<>(peopleCount);
    for (int i = 0; i < peopleCount; i++) {
      long cents = base + (i < remainder ? 1L : 0L);
      shares.add(new Money(cents));
    }
    return List.copyOf(shares);
  }

  /**
   * Splits {@code total} proportionally to positive {@code weights}, distributing leftover cents
   * deterministically via the largest-remainder method (ties broken by lowest index).
   */
  public static List<Money> splitWeighted(Money total, List<BigDecimal> weights) {
    Objects.requireNonNull(total, "total must not be null");
    Objects.requireNonNull(weights, "weights must not be null");
    validatePeopleCount(weights.size());
    if (total.cents() < 0) {
      throw new BillValidationException("Total cannot be negative");
    }

    BigDecimal weightSum = BigDecimal.ZERO;
    for (BigDecimal w : weights) {
      if (w == null || w.compareTo(BigDecimal.ZERO) <= 0) {
        throw new BillValidationException("Every weight must be greater than zero");
      }
      weightSum = weightSum.add(w);
    }

    int n = weights.size();
    long[] floors = new long[n];
    List<RemainderEntry> remainders = new ArrayList<>(n);
    BigDecimal totalCents = BigDecimal.valueOf(total.cents());
    long allocated = 0L;

    for (int i = 0; i < n; i++) {
      BigDecimal numerator = totalCents.multiply(weights.get(i));
      BigDecimal[] divRem = numerator.divideAndRemainder(weightSum);
      long floor = divRem[0].longValueExact();
      floors[i] = floor;
      allocated += floor;
      remainders.add(new RemainderEntry(i, divRem[1]));
    }

    long leftover = total.cents() - allocated;
    remainders.sort(
        Comparator.comparing(RemainderEntry::remainder)
            .reversed()
            .thenComparingInt(RemainderEntry::index));
    for (int i = 0; i < leftover; i++) {
      floors[remainders.get(i).index()]++;
    }

    List<Money> result = new ArrayList<>(n);
    for (long c : floors) {
      result.add(new Money(c));
    }
    return List.copyOf(result);
  }

  /** Evaluates an equal split across named participants including tax and tip. */
  public static SplitReport evaluateEqual(
      Money subtotal, BigDecimal taxPct, BigDecimal tipPct, List<String> names) {
    validateNames(names);
    Totals totals = computeTotals(subtotal, taxPct, tipPct);
    List<Money> subShares = splitEqual(totals.subtotal(), names.size());
    List<Money> taxShares = splitEqual(totals.tax(), names.size());
    List<Money> tipShares = splitEqual(totals.tip(), names.size());
    return buildReport(names, totals, subShares, taxShares, tipShares);
  }

  /** Evaluates a weighted split across named participants including tax and tip. */
  public static SplitReport evaluateWeighted(
      Money subtotal,
      BigDecimal taxPct,
      BigDecimal tipPct,
      List<String> names,
      List<BigDecimal> weights) {
    validateNames(names);
    if (names.size() != weights.size()) {
      throw new BillValidationException("Number of weights must match number of people");
    }
    Totals totals = computeTotals(subtotal, taxPct, tipPct);
    List<Money> subShares = splitWeighted(totals.subtotal(), weights);
    List<Money> taxShares = splitWeighted(totals.tax(), weights);
    List<Money> tipShares = splitWeighted(totals.tip(), weights);
    return buildReport(names, totals, subShares, taxShares, tipShares);
  }

  /**
   * Evaluates an itemized bill where each item is split equally among its assignees and tax/tip
   * are split proportionally to each participant's subtotal share.
   */
  public static SplitReport evaluateItemized(
      List<String> names, List<BillItem> items, BigDecimal taxPct, BigDecimal tipPct) {
    validateNames(names);
    Objects.requireNonNull(items, "items must not be null");
    validatePercent(taxPct, "Tax");
    validatePercent(tipPct, "Tip");
    if (items.isEmpty()) {
      throw new BillValidationException("At least one item is required for itemized split");
    }

    int peopleCount = names.size();
    long[] personSubCents = new long[peopleCount];
    long subtotalSum = 0L;

    for (BillItem item : items) {
      subtotalSum = Math.addExact(subtotalSum, item.price().cents());
      Set<Integer> unique = new HashSet<>(item.assigneeIndices());
      if (unique.size() != item.assigneeIndices().size()) {
        throw new BillValidationException(
            "Duplicate assignee in item '" + item.description() + "'");
      }
      List<Integer> sortedAssignees = new ArrayList<>(unique);
      sortedAssignees.sort(Integer::compareTo);
      for (int idx : sortedAssignees) {
        if (idx < 0 || idx >= peopleCount) {
          throw new BillValidationException("Assignee index out of range: " + idx);
        }
      }
      List<Money> itemParts = splitEqual(item.price(), sortedAssignees.size());
      for (int i = 0; i < sortedAssignees.size(); i++) {
        personSubCents[sortedAssignees.get(i)] += itemParts.get(i).cents();
      }
    }

    Totals totals = computeTotals(new Money(subtotalSum), taxPct, tipPct);
    List<Money> subShares = new ArrayList<>(peopleCount);
    List<BigDecimal> weights = new ArrayList<>(peopleCount);
    for (long c : personSubCents) {
      subShares.add(new Money(c));
      weights.add(BigDecimal.valueOf(c));
    }

    List<Money> taxShares =
        allocateBySubtotalOrEqual(totals.tax(), subShares, weights, subtotalSum);
    List<Money> tipShares =
        allocateBySubtotalOrEqual(totals.tip(), subShares, weights, subtotalSum);
    return buildReport(names, totals, subShares, taxShares, tipShares);
  }

  /** Renders a formatted per-person breakdown table with grand-total sum verification. */
  public static String formatTable(SplitReport report) {
    Objects.requireNonNull(report, "report must not be null");
    StringBuilder sb = new StringBuilder();
    final String rule = "=".repeat(64);
    final String dash = "-".repeat(64);
    sb.append(rule).append('\n');
    sb.append("                         BILL SPLIT SUMMARY\n");
    sb.append(rule).append('\n');
    sb.append(
        String.format(
            Locale.ROOT,
            "%-20s %10s %10s %10s %10s%n",
            "Person",
            "Subtotal",
            "Tax",
            "Tip",
            "Total"));
    sb.append(dash).append('\n');
    long sumTotal = 0L;
    for (PersonShare share : report.shares()) {
      sumTotal += share.total().cents();
      sb.append(
          String.format(
              Locale.ROOT,
              "%-20s %10s %10s %10s %10s%n",
              share.name(),
              share.subtotal().format(),
              share.tax().format(),
              share.tip().format(),
              share.total().format()));
    }
    sb.append(dash).append('\n');
    sb.append(
        String.format(
            Locale.ROOT,
            "%-20s %10s %10s %10s %10s%n",
            "GRAND TOTAL",
            report.totals().subtotal().format(),
            report.totals().tax().format(),
            report.totals().tip().format(),
            report.totals().grandTotal().format()));
    sb.append(
        String.format(
            Locale.ROOT,
            "Verified Sum == Grand Total: %s (%s == %s)%n",
            sumTotal == report.totals().grandTotal().cents(),
            new Money(sumTotal).format(),
            report.totals().grandTotal().format()));
    sb.append(rule).append('\n');
    return sb.toString();
  }

  private static List<Money> allocateBySubtotalOrEqual(
      Money amount, List<Money> subShares, List<BigDecimal> weights, long subtotalSum) {
    if (amount.cents() == 0L) {
      return splitEqual(Money.ZERO, subShares.size());
    }
    if (subtotalSum == 0L) {
      return splitEqual(amount, subShares.size());
    }
    List<Integer> positiveIndices = new ArrayList<>();
    List<BigDecimal> positiveWeights = new ArrayList<>();
    for (int i = 0; i < weights.size(); i++) {
      if (weights.get(i).compareTo(BigDecimal.ZERO) > 0) {
        positiveIndices.add(i);
        positiveWeights.add(weights.get(i));
      }
    }
    List<Money> allocatedPos = splitWeighted(amount, positiveWeights);
    Money[] full = new Money[subShares.size()];
    for (int i = 0; i < full.length; i++) {
      full[i] = Money.ZERO;
    }
    for (int i = 0; i < positiveIndices.size(); i++) {
      full[positiveIndices.get(i)] = allocatedPos.get(i);
    }
    return List.of(full);
  }

  private static SplitReport buildReport(
      List<String> names,
      Totals totals,
      List<Money> subShares,
      List<Money> taxShares,
      List<Money> tipShares) {
    List<PersonShare> rows = new ArrayList<>(names.size());
    long verifySum = 0L;
    for (int i = 0; i < names.size(); i++) {
      Money sub = subShares.get(i);
      Money tax = taxShares.get(i);
      Money tip = tipShares.get(i);
      Money total = sub.plus(tax).plus(tip);
      verifySum += total.cents();
      rows.add(new PersonShare(names.get(i), sub, tax, tip, total));
    }
    if (verifySum != totals.grandTotal().cents()) {
      throw new IllegalStateException("Invariant violated: split sum != grand total");
    }
    return new SplitReport(totals, List.copyOf(rows));
  }

  /** Validates percentage in [0, 100]. */
  public static void validatePercent(BigDecimal pct, String label) {
    Objects.requireNonNull(pct, label + " percentage must not be null");
    if (pct.compareTo(BigDecimal.ZERO) < 0 || pct.compareTo(new BigDecimal("100")) > 0) {
      throw new BillValidationException(label + " percentage must be between 0 and 100");
    }
  }

  private static void validatePeopleCount(int count) {
    if (count < MIN_PEOPLE || count > MAX_PEOPLE) {
      throw new BillValidationException(
          "Number of people must be between " + MIN_PEOPLE + " and " + MAX_PEOPLE);
    }
  }

  private static void validateNames(List<String> names) {
    Objects.requireNonNull(names, "names must not be null");
    validatePeopleCount(names.size());
    for (String name : names) {
      if (name == null || name.isBlank()) {
        throw new BillValidationException("Participant names must not be blank");
      }
    }
  }

  /** Parses a percentage string validated within [0, 100]. */
  public static BigDecimal parsePercentage(String raw, String label) {
    try {
      BigDecimal pct = new BigDecimal(raw.trim()).setScale(4, RoundingMode.HALF_UP);
      validatePercent(pct, label);
      return pct;
    } catch (NumberFormatException ex) {
      throw new BillValidationException("Invalid " + label + " percentage: '" + raw + "'");
    }
  }

  private record RemainderEntry(int index, BigDecimal remainder) {}

  /** Bill subtotal, tax, tip, and grand total. */
  public record Totals(Money subtotal, Money tax, Money tip, Money grandTotal) {}

  /** One participant's itemized split row. */
  public record PersonShare(String name, Money subtotal, Money tax, Money tip, Money total) {}

  /** Complete bill split summary. */
  public record SplitReport(Totals totals, List<PersonShare> shares) {}
}
