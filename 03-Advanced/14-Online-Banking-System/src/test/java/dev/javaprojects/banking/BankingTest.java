package dev.javaprojects.banking;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Deterministic & concurrency stress tests for double-entry ledger, triggers, TOTP, and interest. */
final class BankingTest {

  private static final class MutableClock extends Clock {
    private Instant now;

    MutableClock(Instant initial) {
      this.now = initial;
    }

    void advance(Duration d) {
      this.now = this.now.plus(d);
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
      return now;
    }
  }

  @Test
  void rfc6238TotpVectorsAndMfaLoginEnforcement(@TempDir Path tempDir) {
    byte[] rfcSecret = "12345678901234567890".getBytes(StandardCharsets.US_ASCII);
    assertEquals("94287082", TotpAuthenticator.generateCode(rfcSecret, 59L, 30, 8));
    assertEquals("287082", TotpAuthenticator.generateCode(rfcSecret, 59L, 30, 6));
    assertEquals("65353130", TotpAuthenticator.generateCode(rfcSecret, 20_000_000_000L, 30, 8));

    MutableClock clock = new MutableClock(Instant.ofEpochSecond(59L));
    Database db = new Database(tempDir.resolve("mfa.db"));
    AuthService auth = AuthService.forTests(db, clock);
    String b32 = TotpAuthenticator.encodeBase32(rfcSecret);
    auth.registerUser("mfa_user", "pw-2026".toCharArray(), AuthService.UserRole.CUSTOMER, "Mfa User", b32);

    // Wrong or expired TOTP rejected cleanly
    assertThrows(
        BankingException.class, () -> auth.login("mfa_user", "pw-2026".toCharArray(), "000000"));
    assertEquals("mfa_user", auth.login("mfa_user", "pw-2026".toCharArray(), "287082").username());

    // +30s window still accepted cleanly
    clock.advance(Duration.ofSeconds(30));
    assertEquals("mfa_user", auth.login("mfa_user", "pw-2026".toCharArray(), "287082").username());

    // +90s window rejected cleanly
    clock.advance(Duration.ofSeconds(90));
    assertThrows(
        BankingException.class, () -> auth.login("mfa_user", "pw-2026".toCharArray(), "287082"));
  }

  @Test
  void immutableTriggersIdempotencyDailyLimitReversalMonthlyInterestAndReconcile(
      @TempDir Path tempDir) throws SQLException {
    MutableClock clock = new MutableClock(Instant.parse("2026-06-15T10:00:00Z"));
    Database db = new Database(tempDir.resolve("ledger.db"));
    AuthService auth = AuthService.forTests(db, clock);
    LedgerService ledger = new LedgerService(db, clock);

    long tellerId =
        auth.registerUser("teller", "t-pw".toCharArray(), AuthService.UserRole.TELLER, "Teller", null);
    long aliceId =
        auth.registerUser("alice", "a-pw".toCharArray(), AuthService.UserRole.CUSTOMER, "Alice", null);
    long bobId =
        auth.registerUser("bob", "b-pw".toCharArray(), AuthService.UserRole.CUSTOMER, "Bob", null);

    AuthService.Session teller = auth.login("teller", "t-pw".toCharArray(), null);
    AuthService.Session alice = auth.login("alice", "a-pw".toCharArray(), null);

    long aliceSav =
        ledger.createAccount(aliceId, "SAV-A1", LedgerService.AccountType.SAVINGS, 50_000L, 600);
    long bobChk =
        ledger.createAccount(bobId, "CHK-B1", LedgerService.AccountType.CHECKING, 50_000L, 0);

    // Teller deposit + idempotent withdrawal
    ledger.tellerDeposit(teller, aliceSav, 200_000L, "dep-init", "Opening cash");
    ledger.tellerWithdraw(teller, aliceSav, 10_000L, "wd-1", "ATM cash");
    assertEquals(190_000L, ledger.getBalanceCents(aliceSav));

    // Customer transfer + idempotent retry does NOT double debit
    LedgerService.JournalReceipt first =
        ledger.transfer(alice, aliceSav, bobChk, 30_000L, "tx-idemp-1", "Rent");
    assertFalse(first.replayedIdempotent());
    LedgerService.JournalReceipt replay =
        ledger.transfer(alice, aliceSav, bobChk, 30_000L, "tx-idemp-1", "Rent");
    assertTrue(replay.replayedIdempotent());
    assertEquals(first.journalId(), replay.journalId());
    assertEquals(160_000L, ledger.getBalanceCents(aliceSav));
    assertEquals(30_000L, ledger.getBalanceCents(bobChk));

    // Daily limit ($500.00 = 50_000 cents): already spent 30_000 -> 25_000 more blocked!
    BankingException limitEx =
        assertThrows(
            BankingException.class,
            () -> ledger.transfer(alice, aliceSav, bobChk, 25_000L, "tx-over-limit", "Too high"));
    assertEquals(BankingException.ErrorCode.DAILY_LIMIT_EXCEEDED, limitEx.code());

    // Customer cannot reverse; Teller reverses first transfer cleanly -> balances restore
    assertThrows(
        BankingException.class,
        () -> ledger.reverseTransaction(alice, first.journalId(), "rev-unauth", "No"));
    ledger.reverseTransaction(teller, first.journalId(), "rev-1", "Erroneous transfer");
    assertEquals(190_000L, ledger.getBalanceCents(aliceSav));
    assertEquals(0L, ledger.getBalanceCents(bobChk));

    // Monthly interest (6.00% APY on 190_000 cents = 190_000 * 0.06 / 12 = 950 cents) idempotent
    assertEquals(1, ledger.postMonthlyInterest(teller, YearMonth.of(2026, 6)));
    assertEquals(0, ledger.postMonthlyInterest(teller, YearMonth.of(2026, 6)));
    assertEquals(190_950L, ledger.getBalanceCents(aliceSav));

    // SQLite triggers MUST abort UPDATE/DELETE on journal_entries & postings
    try (Connection conn = db.openConnection();
        Statement st = conn.createStatement()) {
      assertThrows(
          SQLException.class,
          () -> st.executeUpdate("UPDATE postings SET amount_cents = 999999 WHERE id = 1"));
      assertThrows(
          SQLException.class, () -> st.executeUpdate("DELETE FROM journal_entries WHERE id = 1"));
    }

    assertTrue(ledger.reconcile().balanced());
  }

  @Test
  void sixteenThreadsFiveHundredConcurrentTransfersPreserveConservation(@TempDir Path tempDir)
      throws Exception {
    Clock clock = Clock.fixed(Instant.parse("2026-07-01T12:00:00Z"), ZoneOffset.UTC);
    Database db = new Database(tempDir.resolve("stress.db"));
    AuthService auth = AuthService.forTests(db, clock);
    LedgerService ledger = new LedgerService(db, clock);

    long tellerId =
        auth.registerUser("teller", "t-pw".toCharArray(), AuthService.UserRole.TELLER, "Teller", null);
    AuthService.Session teller = auth.login("teller", "t-pw".toCharArray(), null);

    int numAccounts = 8;
    long[] acctIds = new long[numAccounts];
    AuthService.Session[] owners = new AuthService.Session[numAccounts];
    long perAccountStart = 100_000L;
    for (int i = 0; i < numAccounts; i++) {
      long uid =
          auth.registerUser(
              "u" + i, "pw".toCharArray(), AuthService.UserRole.CUSTOMER, "User " + i, null);
      owners[i] = auth.login("u" + i, "pw".toCharArray(), null);
      acctIds[i] =
          ledger.createAccount(uid, "CHK-" + i, LedgerService.AccountType.CHECKING, 0L, 0);
      ledger.tellerDeposit(teller, acctIds[i], perAccountStart, "seed-" + i, "Initial capital");
    }

    int threadCount = 16;
    int totalTransfers = 500;
    CountDownLatch startGate = new CountDownLatch(1);
    AtomicInteger nextTx = new AtomicInteger(0);
    AtomicInteger succeeded = new AtomicInteger(0);
    AtomicInteger unexpectedErrors = new AtomicInteger(0);

    ExecutorService pool = Executors.newFixedThreadPool(threadCount);
    List<Future<?>> futures = new ArrayList<>();
    for (int t = 0; t < threadCount; t++) {
      final int threadIdx = t;
      futures.add(
          pool.submit(
              () -> {
                Random rng = new Random(1000L + threadIdx);
                startGate.await();
                while (true) {
                  int idx = nextTx.getAndIncrement();
                  if (idx >= totalTransfers) {
                    break;
                  }
                  int from = rng.nextInt(numAccounts);
                  int to = (from + 1 + rng.nextInt(numAccounts - 1)) % numAccounts;
                  long amt = 100L + rng.nextInt(5_000);
                  try {
                    ledger.transfer(
                        owners[from], acctIds[from], acctIds[to], amt, "stress-" + idx, "Stress");
                    succeeded.incrementAndGet();
                  } catch (BankingException ex) {
                    if (ex.code() != BankingException.ErrorCode.INSUFFICIENT_FUNDS) {
                      unexpectedErrors.incrementAndGet();
                    }
                  }
                }
                return null;
              }));
    }

    startGate.countDown();
    for (Future<?> f : futures) {
      f.get();
    }
    pool.shutdown();

    assertEquals(0, unexpectedErrors.get());
    assertTrue(succeeded.get() > 400, "Expected nearly all stress transfers to succeed");

    long customerSum = 0L;
    for (long id : acctIds) {
      long bal = ledger.getBalanceCents(id);
      assertTrue(bal >= 0);
      customerSum += bal;
    }
    assertEquals(numAccounts * perAccountStart, customerSum);
    LedgerService.ReconcileReport report = ledger.reconcile();
    assertTrue(report.balanced(), report.details());
    assertEquals(0L, report.globalNetCents());
  }
}
