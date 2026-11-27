package dev.javaprojects.splitexpense;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Sealed expense allocation hierarchy allocating exact minor units (cents) via deterministic
 * largest-remainder rounding so member shares always sum exactly to {@code totalCents}.
 */
public sealed interface SplitStrategy
    permits SplitStrategy.Equal, SplitStrategy.Exact, SplitStrategy.Percent, SplitStrategy.Shares {

  /** Allocates {@code totalCents} across ordered participants using largest-remainder math. */
  Map<Long, Long> allocate(long totalCents);

  /** Equal division across a non-empty subset of member ids. */
  record Equal(List<Long> memberIds) implements SplitStrategy {
    /** Copies participant IDs defensively. */
    public Equal {
      if (memberIds == null || memberIds.isEmpty()) {
        throw new SplitExpenseException("Equal split requires at least one participant");
      }
      memberIds = List.copyOf(memberIds);
    }

    @Override
    public Map<Long, Long> allocate(long totalCents) {
      validatePositiveTotal(totalCents);
      int n = memberIds.size();
      long base = totalCents / n;
      long remainder = totalCents % n;
      Map<Long, Long> out = new LinkedHashMap<>();
      for (int i = 0; i < n; i++) {
        long share = base + (i < remainder ? 1L : 0L);
        out.put(memberIds.get(i), share);
      }
      return out;
    }
  }

  /** Explicit per-member cent amounts required to sum strictly to {@code totalCents}. */
  record Exact(Map<Long, Long> amountsByMember) implements SplitStrategy {
    /** Copies amount map defensively and validates non-negative values. */
    public Exact {
      if (amountsByMember == null || amountsByMember.isEmpty()) {
        throw new SplitExpenseException("Exact split requires at least one participant");
      }
      amountsByMember = Map.copyOf(amountsByMember);
    }

    @Override
    public Map<Long, Long> allocate(long totalCents) {
      validatePositiveTotal(totalCents);
      long sum = 0L;
      Map<Long, Long> out = new LinkedHashMap<>();
      for (Map.Entry<Long, Long> entry : amountsByMember.entrySet()) {
        long amt = entry.getValue();
        if (amt < 0L) {
          throw new SplitExpenseException("Exact split amount cannot be negative");
        }
        sum = Math.addExact(sum, amt);
        out.put(entry.getKey(), amt);
      }
      if (sum != totalCents) {
        throw new SplitExpenseException(
            "Exact amounts sum (" + sum + ") does not equal expense total (" + totalCents + ")");
      }
      return out;
    }
  }

  /** Percentage split whose member percentages must sum strictly to 100. */
  record Percent(Map<Long, BigDecimal> percentsByMember) implements SplitStrategy {
    private static final BigDecimal HUNDRED = new BigDecimal("100");

    /** Copies percentage map defensively. */
    public Percent {
      if (percentsByMember == null || percentsByMember.isEmpty()) {
        throw new SplitExpenseException("Percent split requires at least one participant");
      }
      percentsByMember = new LinkedHashMap<>(percentsByMember);
    }

    @Override
    public Map<Long, Long> allocate(long totalCents) {
      validatePositiveTotal(totalCents);
      BigDecimal sumPct = BigDecimal.ZERO;
      List<Long> ids = new ArrayList<>();
      for (Map.Entry<Long, BigDecimal> entry : percentsByMember.entrySet()) {
        BigDecimal pct = Objects.requireNonNull(entry.getValue(), "Percent cannot be null");
        if (pct.signum() < 0) {
          throw new SplitExpenseException("Percentage cannot be negative: " + pct);
        }
        sumPct = sumPct.add(pct);
        ids.add(entry.getKey());
      }
      if (sumPct.compareTo(HUNDRED) != 0) {
        throw new SplitExpenseException(
            "Percentages must sum to 100, got: " + sumPct.toPlainString());
      }

      List<RemainderSlot> slots = new ArrayList<>(ids.size());
      long floorSum = 0L;
      for (int i = 0; i < ids.size(); i++) {
        long id = ids.get(i);
        BigDecimal numerator = BigDecimal.valueOf(totalCents).multiply(percentsByMember.get(id));
        BigDecimal[] divRem = numerator.divideAndRemainder(HUNDRED);
        long floor = divRem[0].longValueExact();
        floorSum = Math.addExact(floorSum, floor);
        slots.add(new RemainderSlot(i, id, floor, divRem[1]));
      }
      return distributeRemainder(slots, Math.toIntExact(totalCents - floorSum));
    }
  }

  /** Proportional integer-share split distributed via exact largest-remainder rounding. */
  record Shares(Map<Long, Integer> sharesByMember) implements SplitStrategy {
    /** Copies share weights defensively. */
    public Shares {
      if (sharesByMember == null || sharesByMember.isEmpty()) {
        throw new SplitExpenseException("Shares split requires at least one participant");
      }
      sharesByMember = new LinkedHashMap<>(sharesByMember);
    }

    @Override
    public Map<Long, Long> allocate(long totalCents) {
      validatePositiveTotal(totalCents);
      long totalShares = 0L;
      List<Long> ids = new ArrayList<>();
      for (Map.Entry<Long, Integer> entry : sharesByMember.entrySet()) {
        int share = Objects.requireNonNull(entry.getValue(), "Share weight cannot be null");
        if (share < 0) {
          throw new SplitExpenseException("Share weight cannot be negative: " + share);
        }
        totalShares = Math.addExact(totalShares, share);
        ids.add(entry.getKey());
      }
      if (totalShares <= 0L) {
        throw new SplitExpenseException("Total shares must be greater than zero");
      }

      BigInteger denom = BigInteger.valueOf(totalShares);
      List<RemainderSlot> slots = new ArrayList<>(ids.size());
      long floorSum = 0L;
      for (int i = 0; i < ids.size(); i++) {
        long id = ids.get(i);
        BigInteger num =
            BigInteger.valueOf(totalCents).multiply(BigInteger.valueOf(sharesByMember.get(id)));
        BigInteger[] divRem = num.divideAndRemainder(denom);
        long floor = divRem[0].longValueExact();
        floorSum = Math.addExact(floorSum, floor);
        slots.add(new RemainderSlot(i, id, floor, new BigDecimal(divRem[1])));
      }
      return distributeRemainder(slots, Math.toIntExact(totalCents - floorSum));
    }
  }

  /** Intermediate fractional slot for deterministic largest-remainder tie-breaking. */
  record RemainderSlot(int index, long memberId, long floorCents, BigDecimal remainder) {}

  private static Map<Long, Long> distributeRemainder(List<RemainderSlot> slots, int leftover) {
    List<RemainderSlot> byRemainder = new ArrayList<>(slots);
    byRemainder.sort(
        Comparator.comparing(RemainderSlot::remainder, Comparator.reverseOrder())
            .thenComparingInt(RemainderSlot::index));
    Map<Long, Long> result = new LinkedHashMap<>();
    for (RemainderSlot s : slots) {
      result.put(s.memberId(), s.floorCents());
    }
    for (int i = 0; i < leftover; i++) {
      long id = byRemainder.get(i).memberId();
      result.put(id, result.get(id) + 1L);
    }
    return result;
  }

  private static void validatePositiveTotal(long totalCents) {
    if (totalCents <= 0L) {
      throw new SplitExpenseException("Expense amount must be positive cents: " + totalCents);
    }
  }
}
