package dev.javaprojects.splitexpense;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.PriorityQueue;

/**
 * Computes minimum-transfer settle-up suggestions via the greedy largest-creditor /
 * largest-debtor matching algorithm.
 */
public final class Settler {
  /** Suggested single repayment settling debt from {@code fromMemberId} to {@code toMemberId}. */
  public record Transfer(long fromMemberId, long toMemberId, long amountCents) {}

  private static final class BalanceNode {
    final long memberId;
    long cents;

    BalanceNode(long memberId, long cents) {
      this.memberId = memberId;
      this.cents = cents;
    }
  }

  private Settler() {}

  /**
   * Computes greedy minimum-transfer settlements resolving all non-zero net balances. Positive
   * balances denote net creditors; negative balances denote net debtors.
   */
  public static List<Transfer> computeTransfers(Map<Long, Long> netBalancesByMember) {
    Objects.requireNonNull(netBalancesByMember, "netBalancesByMember must not be null");
    long total = 0L;
    PriorityQueue<BalanceNode> creditors =
        new PriorityQueue<>(
            Comparator.comparingLong((BalanceNode n) -> -n.cents)
                .thenComparingLong(n -> n.memberId));
    PriorityQueue<BalanceNode> debtors =
        new PriorityQueue<>(
            Comparator.comparingLong((BalanceNode n) -> -n.cents)
                .thenComparingLong(n -> n.memberId));

    for (Map.Entry<Long, Long> e : netBalancesByMember.entrySet()) {
      long bal = e.getValue();
      total = Math.addExact(total, bal);
      if (bal > 0L) {
        creditors.add(new BalanceNode(e.getKey(), bal));
      } else if (bal < 0L) {
        debtors.add(new BalanceNode(e.getKey(), -bal));
      }
    }
    if (total != 0L) {
      throw new SplitExpenseException("Group net balances must sum to 0, got: " + total);
    }

    List<Transfer> transfers = new ArrayList<>();
    while (!creditors.isEmpty() && !debtors.isEmpty()) {
      BalanceNode cred = creditors.poll();
      BalanceNode debt = debtors.poll();
      long pay = Math.min(cred.cents, debt.cents);
      transfers.add(new Transfer(debt.memberId, cred.memberId, pay));
      cred.cents -= pay;
      debt.cents -= pay;
      if (cred.cents > 0L) {
        creditors.add(cred);
      }
      if (debt.cents > 0L) {
        debtors.add(debt);
      }
    }
    return List.copyOf(transfers);
  }
}
