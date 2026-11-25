package dev.javaprojects.atm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AtmSimulationTest {
  private static MutableClock fixedUtc(String iso) {
    return new MutableClock(Instant.parse(iso));
  }

  @Test
  void lockoutPersistsAcrossReloadAfterThreeFailedAttempts(@TempDir Path dir) throws IOException {
    MutableClock clock = fixedUtc("2026-04-01T10:00:00Z");
    Bank bank = new Bank(dir, clock);
    AtmSession session = new AtmSession(bank);

    assertThrows(AtmException.class, () -> session.login("1001", "0000"));
    assertThrows(AtmException.class, () -> session.login("1001", "0001"));
    AtmException lockEx =
        assertThrows(AtmException.class, () -> session.login("1001", "0002"));
    assertTrue(lockEx.getMessage().contains("LOCKED"));

    // Reload from CSV and verify even correct PIN stays locked
    Bank reloadedBank = new Bank(dir, clock);
    AtmSession reloadedSession = new AtmSession(reloadedBank);
    AtmException afterRestart =
        assertThrows(AtmException.class, () -> reloadedSession.login("1001", "4321"));
    assertTrue(afterRestart.getMessage().contains("locked"));
    assertTrue(reloadedBank.findAccount("1001").orElseThrow().locked());
  }

  @Test
  void rejectsInvalidWithdrawMultiplesDailyLimitsAndInsufficientFunds(@TempDir Path dir)
      throws IOException {
    MutableClock clock = fixedUtc("2026-04-01T09:00:00Z");
    Bank bank = new Bank(dir, clock);
    AtmSession session = new AtmSession(bank);
    session.login("1002", "2468"); // balance 120,000

    assertThrows(AtmException.class, () -> session.withdraw(150));
    assertThrows(AtmException.class, () -> session.withdraw(20_100));
    assertThrows(AtmException.class, () -> session.deposit(0));
    assertThrows(AtmException.class, () -> session.deposit(-500));

    // Accumulate up to 50,000 daily limit: 20k + 20k + 10k ok; next 100 blocked
    session.withdraw(20_000);
    session.withdraw(20_000);
    session.withdraw(10_000);
    assertThrows(AtmException.class, () -> session.withdraw(100));

    // Next day resets daily limit; balance is 70,000 -> withdraw 80,000 blocked? Wait 20k max per tx,
    // test insufficient funds on smaller balance account 1003 (35,000 balance):
    session.logout();
    session.login("1003", "1357");
    session.withdraw(20_000); // 15,000 left
    assertThrows(AtmException.class, () -> session.withdraw(16_000));
  }

  @Test
  void enforcesPinRulesAndMiniStatementOrder(@TempDir Path dir) throws IOException {
    MutableClock clock = fixedUtc("2026-04-01T12:00:00Z");
    Bank bank = new Bank(dir, clock);
    AtmSession session = new AtmSession(bank);
    session.login("1001", "4321");

    assertThrows(AtmException.class, () -> session.changePin("4321", "4321")); // same
    assertThrows(AtmException.class, () -> session.changePin("4321", "7777")); // identical digits
    assertThrows(AtmException.class, () -> session.changePin("4321", "12a4")); // non-digit
    assertThrows(AtmException.class, () -> session.changePin("4321", "123")); // short

    session.changePin("4321", "5678");
    for (int i = 1; i <= 6; i++) {
      clock.advanceSeconds(10);
      session.deposit(i * 100L);
    }

    List<Transaction> mini = session.miniStatement();
    assertEquals(5, mini.size());
    // Newest-first: deposits 600, 500, 400, 300, 200
    assertEquals(600L, mini.get(0).amount());
    assertEquals(200L, mini.get(4).amount());
  }

  private static final class MutableClock extends Clock {
    private final AtomicReference<Instant> current;

    private MutableClock(Instant initial) {
      this.current = new AtomicReference<>(initial);
    }

    void advanceSeconds(long seconds) {
      current.updateAndGet(t -> t.plusSeconds(seconds));
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return current.get();
    }
  }
}
