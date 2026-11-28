package dev.javaprojects.banking;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.YearMonth;
import java.util.Comparator;
import java.util.stream.Stream;

/** CLI entry point supporting double-entry ledger {@code --demo}, reconcile, and help usage. */
public final class Main {
  private Main() {}

  /** Main CLI entrypoint returning non-zero exit code on failure. */
  public static void main(String[] args) {
    try {
      run(args);
    } catch (BankingException ex) {
      System.err.println("Error (" + ex.code() + "): " + ex.getMessage());
      System.exit(2);
    }
  }

  static void run(String[] args) {
    if (args.length == 0) {
      printUsage();
      throw new BankingException(
          BankingException.ErrorCode.VALIDATION, "Specify --demo, --reconcile, or --help.");
    }
    switch (args[0]) {
      case "-h", "--help" -> printUsage();
      case "--demo" -> runDemo();
      case "--reconcile" -> {
        Path dbPath = args.length >= 2 ? Path.of(args[1]) : Path.of("bank-ledger.db");
        LedgerService ledger = new LedgerService(new Database(dbPath), Clock.systemUTC());
        LedgerService.ReconcileReport rep = ledger.reconcile();
        System.out.println(rep.details() + " (netCents=" + rep.globalNetCents() + ")");
        if (!rep.balanced()) {
          throw new BankingException(
              BankingException.ErrorCode.IMMUTABLE_LEDGER, rep.details());
        }
      }
      default ->
          throw new BankingException(
              BankingException.ErrorCode.VALIDATION, "Unknown option: " + args[0]);
    }
  }

  private static void runDemo() {
    Path tmp = null;
    try {
      tmp = Files.createTempDirectory("bank-demo-");
      Database db = new Database(tmp.resolve("demo-bank.db"));
      Clock clock = Clock.systemUTC();
      AuthService auth = AuthService.forTests(db, clock);
      LedgerService ledger = new LedgerService(db, clock);

      long tellerId =
          auth.registerUser(
              "teller_fict", "teller-demo-pw".toCharArray(), AuthService.UserRole.TELLER,
              "Teller Morgan", null);
      String aliceTotp = TotpAuthenticator.generateBase32Secret();
      long aliceId =
          auth.registerUser(
              "alice_fict", "alice-demo-pw".toCharArray(), AuthService.UserRole.CUSTOMER,
              "Alice Fictional", aliceTotp);
      long bobId =
          auth.registerUser(
              "bob_fict", "bob-demo-pw".toCharArray(), AuthService.UserRole.CUSTOMER,
              "Bob Fictional", null);

      AuthService.Session teller = auth.login("teller_fict", "teller-demo-pw".toCharArray(), null);
      String liveOtp =
          TotpAuthenticator.generateCode(
              TotpAuthenticator.decodeBase32(aliceTotp), clock.instant().getEpochSecond(), 30, 6);
      AuthService.Session alice = auth.login("alice_fict", "alice-demo-pw".toCharArray(), liveOtp);

      long aliceSav =
          ledger.createAccount(
              aliceId, "SAV-1001", LedgerService.AccountType.SAVINGS, 50_000L, 480);
      long bobChk =
          ledger.createAccount(
              bobId, "CHK-2001", LedgerService.AccountType.CHECKING, 50_000L, 0);

      ledger.tellerDeposit(teller, aliceSav, 100_000L, "dep-1", "Initial fictional deposit");
      LedgerService.JournalReceipt tx =
          ledger.transfer(alice, aliceSav, bobChk, 25_000L, "tx-alice-1", "Invoice demo");
      ledger.transfer(alice, aliceSav, bobChk, 25_000L, "tx-alice-1", "Idempotent retry");
      ledger.postMonthlyInterest(teller, YearMonth.now(clock));
      LedgerService.ReconcileReport rep = ledger.reconcile();

      System.out.println(
          "JournalId="
              + tx.journalId()
              + " AliceCents="
              + ledger.getBalanceCents(aliceSav)
              + " BobCents="
              + ledger.getBalanceCents(bobChk)
              + " Balanced="
              + rep.balanced());
    } catch (IOException ex) {
      throw new BankingException(BankingException.ErrorCode.STORAGE, "Demo failed", ex);
    } finally {
      deleteTree(tmp);
    }
  }

  private static void deleteTree(Path root) {
    if (root == null || !Files.exists(root)) {
      return;
    }
    try (Stream<Path> walk = Files.walk(root)) {
      walk.sorted(Comparator.reverseOrder())
          .forEach(
              p -> {
                try {
                  Files.deleteIfExists(p);
                } catch (IOException ignored) {
                  // Best-effort temp cleanup.
                }
              });
    } catch (IOException ignored) {
      // Best-effort cleanup.
    }
  }

  private static void printUsage() {
    System.out.println(
        """
        Usage: java -jar online-banking-system-1.0.0.jar [options]
          --demo              Run double-entry TOTP, idempotency, interest, and reconcile demo
          --reconcile [db]    Verify double-entry SQLite ledger balance invariants
          -h, --help          Show help text
        """);
  }
}
