package dev.javaprojects.billsplitter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class BillSplitterTest {
  @Test
  void splitsHundredAmongThreeAndOneCentAmongThree() {
    List<Money> hundredSplit = Bill.splitEqual(Money.parseNonNegative("100.00"), 3);
    assertEquals(List.of(new Money(3334), new Money(3333), new Money(3333)), hundredSplit);

    List<Money> pennySplit = Bill.splitEqual(Money.parseNonNegative("0.01"), 3);
    assertEquals(List.of(new Money(1), Money.ZERO, Money.ZERO), pennySplit);
  }

  @Test
  void splitsWeightedOneTwoThreeOfHundred() {
    List<BigDecimal> weights = List.of(BigDecimal.ONE, BigDecimal.valueOf(2), BigDecimal.valueOf(3));
    List<Money> parts = Bill.splitWeighted(Money.parseNonNegative("100.00"), weights);
    // 10000/6 = 1666.666..., 3333.333..., 5000.0 -> largest remainder on index 0 (+1) -> 1667, 3333, 5000
    assertEquals(List.of(new Money(1667), new Money(3333), new Money(5000)), parts);
  }

  @Test
  void itemizedSplitWithTaxAndTipSumsToGrandTotal() {
    List<String> names = List.of("Alex", "Jordan", "Dana");
    List<BillItem> items =
        List.of(
            new BillItem("Pizza", Money.parseNonNegative("25.00"), List.of(0, 1, 2)),
            new BillItem("Pasta", Money.parseNonNegative("18.00"), List.of(1)));
    Bill.SplitReport report =
        Bill.evaluateItemized(names, items, new BigDecimal("10"), new BigDecimal("15"));
    long sum = report.shares().stream().mapToLong(s -> s.total().cents()).sum();
    assertEquals(report.totals().grandTotal().cents(), sum);
    assertTrue(Bill.formatTable(report).contains("Verified Sum == Grand Total: true"));
  }

  @Test
  void rejectsNegativeThreeDecimalsAndZeroPeople() {
    assertThrows(BillValidationException.class, () -> Money.parseNonNegative("-1.00"));
    assertThrows(BillValidationException.class, () -> Money.parseNonNegative("10.123"));
    assertThrows(BillValidationException.class, () -> Money.parseNonNegative("10.100"));
    assertThrows(BillValidationException.class, () -> Money.parseNonNegative("abc"));
    assertThrows(BillValidationException.class, () -> Bill.splitEqual(new Money(1000), 0));
    assertThrows(BillValidationException.class, () -> Bill.splitEqual(new Money(1000), 51));
    assertThrows(
        BillValidationException.class,
        () -> Bill.computeTotals(new Money(100), new BigDecimal("101"), BigDecimal.ZERO));
  }

  @Test
  void seededPropertyTestForThousandRandomInputsAlwaysSumsToTotal() {
    Random random = new Random(99L);
    for (int i = 0; i < 1000; i++) {
      int people = 1 + random.nextInt(50);
      long cents = random.nextInt(1_000_000);
      BigDecimal tax = BigDecimal.valueOf(random.nextInt(3000), 2);
      BigDecimal tip = BigDecimal.valueOf(random.nextInt(3000), 2);
      List<String> names = new ArrayList<>(people);
      List<BigDecimal> weights = new ArrayList<>(people);
      for (int p = 0; p < people; p++) {
        names.add("P" + (p + 1));
        weights.add(BigDecimal.valueOf(1 + random.nextInt(100)));
      }
      Bill.SplitReport eq = Bill.evaluateEqual(new Money(cents), tax, tip, names);
      long eqSum = eq.shares().stream().mapToLong(s -> s.total().cents()).sum();
      assertEquals(eq.totals().grandTotal().cents(), eqSum);

      Bill.SplitReport wt = Bill.evaluateWeighted(new Money(cents), tax, tip, names, weights);
      long wtSum = wt.shares().stream().mapToLong(s -> s.total().cents()).sum();
      assertEquals(wt.totals().grandTotal().cents(), wtSum);
    }
  }
}
