package dev.javaprojects.splitexpense;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;

class SplitExpenseTest {
  @Test
  void testsUnevenCentsPercentAndExactValidationKnownFourPersonTransferAndEditDeleteSettlement() {
    // 10.00 split equally among 3 -> 334, 333, 333 cents
    Map<Long, Long> eq = new SplitStrategy.Equal(List.of(1L, 2L, 3L)).allocate(1000L);
    assertEquals(334L, eq.get(1L));
    assertEquals(333L, eq.get(2L));
    assertEquals(333L, eq.get(3L));

    // Reject percentages not summing to 100 and mismatched exact amounts
    assertThrows(
        SplitExpenseException.class,
        () ->
            new SplitStrategy.Percent(
                    Map.of(1L, new BigDecimal("40"), 2L, new BigDecimal("59")))
                .allocate(1000L));
    assertThrows(
        SplitExpenseException.class,
        () -> new SplitStrategy.Exact(Map.of(1L, 400L, 2L, 500L)).allocate(1000L));

    try (Database db = Database.openInMemory()) {
      LedgerService ledger = new LedgerService(db);
      List<Member> members =
          ledger.createGroup("House", List.of("Alice", "Bob", "Carol", "Dave"));
      long gid = members.get(0).groupId();
      long a = members.get(0).id();
      long b = members.get(1).id();
      long c = members.get(2).id();
      long d = members.get(3).id();

      // Known 4-person example: Alice pays $120 split equally -> exactly 3 transfers ($30 each)
      Expense e1 =
          ledger.addExpense(
              gid,
              a,
              "Utilities",
              LocalDate.of(2026, 6, 1),
              12000L,
              new SplitStrategy.Equal(List.of(a, b, c, d)));
      List<Settler.Transfer> plan3 = ledger.suggestSettlements(gid);
      assertEquals(3, plan3.size());
      for (Settler.Transfer t : plan3) {
        assertEquals(a, t.toMemberId());
        assertEquals(3000L, t.amountCents());
      }

      // Edit e1 -> change to $80 -> balances recompute cleanly to $20 owed each
      ledger.editExpense(
          e1.id(),
          a,
          "Utilities Revised",
          LocalDate.of(2026, 6, 1),
          8000L,
          new SplitStrategy.Equal(List.of(a, b, c, d)));
      Map<Long, Long> afterEdit = ledger.computeNetBalances(gid);
      assertEquals(6000L, afterEdit.get(a));
      assertEquals(-2000L, afterEdit.get(b));

      // Add temporary expense then delete it -> restores previous balances exactly
      Expense temp =
          ledger.addExpense(
              gid,
              b,
              "Wrong entry",
              LocalDate.of(2026, 6, 2),
              4000L,
              new SplitStrategy.Shares(Map.of(a, 1, b, 3)));
      assertTrue(ledger.deleteExpense(temp.id()));
      assertEquals(afterEdit, ledger.computeNetBalances(gid));

      // Recording settlements from Bob, Carol, Dave zeroes every member balance
      for (long debtor : List.of(b, c, d)) {
        ledger.recordSettlement(gid, debtor, a, 2000L, LocalDate.of(2026, 6, 3));
      }
      Map<Long, Long> finalBal = ledger.computeNetBalances(gid);
      assertEquals(0L, finalBal.get(a));
      assertEquals(0L, finalBal.get(b));
      assertEquals(0L, finalBal.get(c));
      assertEquals(0L, finalBal.get(d));
      assertTrue(ledger.suggestSettlements(gid).isEmpty());

      String md = ledger.exportMarkdownSummary(gid);
      assertTrue(md.contains("All balances settled."));
      assertTrue(ledger.exportCsvSummary(gid).contains("Alice,0.00"));
    }
  }

  @Test
  void propertyTestBalancesAlwaysSumToZeroAcrossThousandSeededScenarios() {
    Random rnd = new Random(20260601L);
    for (int scenario = 0; scenario < 1000; scenario++) {
      int memberCount = 2 + rnd.nextInt(19); // 2..20 members
      Map<Long, Long> balances = new LinkedHashMap<>();
      List<Long> memberIds = new ArrayList<>(memberCount);
      for (int m = 1; m <= memberCount; m++) {
        long id = m;
        memberIds.add(id);
        balances.put(id, 0L);
      }

      int expenseCount = 1 + rnd.nextInt(6);
      for (int e = 0; e < expenseCount; e++) {
        long totalCents = 1L + rnd.nextInt(50_000);
        long payer = memberIds.get(rnd.nextInt(memberCount));
        int mode = rnd.nextInt(3);
        SplitStrategy strategy =
            switch (mode) {
              case 0 -> {
                int subsetSize = 1 + rnd.nextInt(memberCount);
                yield new SplitStrategy.Equal(memberIds.subList(0, subsetSize));
              }
              case 1 -> {
                Map<Long, Integer> shares = new LinkedHashMap<>();
                for (Long id : memberIds) {
                  shares.put(id, 1 + rnd.nextInt(10));
                }
                yield new SplitStrategy.Shares(shares);
              }
              default -> {
                Map<Long, BigDecimal> pcts = new LinkedHashMap<>();
                int remaining = 100;
                for (int i = 0; i < memberCount - 1; i++) {
                  int slice = remaining == 0 ? 0 : rnd.nextInt(remaining + 1);
                  remaining -= slice;
                  pcts.put(memberIds.get(i), BigDecimal.valueOf(slice));
                }
                pcts.put(memberIds.get(memberCount - 1), BigDecimal.valueOf(remaining));
                yield new SplitStrategy.Percent(pcts);
              }
            };

        Map<Long, Long> split = strategy.allocate(totalCents);
        long splitSum = split.values().stream().mapToLong(Long::longValue).sum();
        assertEquals(totalCents, splitSum);

        balances.put(payer, balances.get(payer) + totalCents);
        for (Map.Entry<Long, Long> entry : split.entrySet()) {
          balances.put(entry.getKey(), balances.get(entry.getKey()) - entry.getValue());
        }
      }

      long netSum = balances.values().stream().mapToLong(Long::longValue).sum();
      assertEquals(0L, netSum);

      // Applying recommended settle-up transfers zeroes every balance
      List<Settler.Transfer> transfers = Settler.computeTransfers(balances);
      for (Settler.Transfer t : transfers) {
        balances.put(t.fromMemberId(), balances.get(t.fromMemberId()) + t.amountCents());
        balances.put(t.toMemberId(), balances.get(t.toMemberId()) - t.amountCents());
      }
      for (Long b : balances.values()) {
        assertEquals(0L, b.longValue());
      }
    }
  }
}
