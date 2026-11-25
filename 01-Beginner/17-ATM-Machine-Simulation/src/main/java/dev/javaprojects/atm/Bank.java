package dev.javaprojects.atm;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** CSV-backed fictional bank repository storing accounts and transactions. */
public final class Bank {
  private static final String ACCOUNTS_HEADER =
      "accountNumber,holderName,pin,balance,locked,failedAttempts";
  private static final String TX_HEADER =
      "id,accountNumber,type,amount,balanceAfter,timestamp,note";

  private final Path accountsPath;
  private final Path transactionsPath;
  private final Clock clock;

  private final Map<String, Account> accounts = new LinkedHashMap<>();
  private final List<Transaction> transactions = new ArrayList<>();
  private long nextTxId = 1L;

  /**
   * Opens the bank repository in {@code dataDir}, seeding fictional sample accounts if {@code
   * accounts.csv} does not exist yet.
   */
  public Bank(Path dataDir, Clock clock) throws IOException {
    Objects.requireNonNull(dataDir, "dataDir must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.accountsPath = dataDir.resolve("accounts.csv");
    this.transactionsPath = dataDir.resolve("transactions.csv");
    loadOrSeedDefaults();
  }

  /** Reloads accounts and transactions from CSV files. */
  public void reload() throws IOException {
    accounts.clear();
    transactions.clear();
    if (Files.exists(accountsPath)) {
      List<String> lines = Files.readAllLines(accountsPath, StandardCharsets.UTF_8);
      for (int i = 0; i < lines.size(); i++) {
        String trimmed = lines.get(i).trim();
        if (trimmed.isEmpty() || (i == 0 && trimmed.equalsIgnoreCase(ACCOUNTS_HEADER))) {
          continue;
        }
        String[] parts = trimmed.split(",", -1);
        if (parts.length != 6) {
          throw new AtmException("Corrupt accounts.csv row at line " + (i + 1));
        }
        Account acc =
            new Account(
                parts[0],
                parts[1],
                parts[2],
                Long.parseLong(parts[3].trim()),
                Boolean.parseBoolean(parts[4].trim()),
                Integer.parseInt(parts[5].trim()));
        accounts.put(acc.accountNumber(), acc);
      }
    }
    long maxTx = 0L;
    if (Files.exists(transactionsPath)) {
      List<String> lines = Files.readAllLines(transactionsPath, StandardCharsets.UTF_8);
      for (int i = 0; i < lines.size(); i++) {
        String trimmed = lines.get(i).trim();
        if (trimmed.isEmpty() || (i == 0 && trimmed.equalsIgnoreCase(TX_HEADER))) {
          continue;
        }
        String[] parts = trimmed.split(",", -1);
        if (parts.length != 7) {
          throw new AtmException("Corrupt transactions.csv row at line " + (i + 1));
        }
        long id = Long.parseLong(parts[0].trim());
        Transaction tx =
            new Transaction(
                id,
                parts[1],
                Transaction.Type.valueOf(parts[2].trim()),
                Long.parseLong(parts[3].trim()),
                Long.parseLong(parts[4].trim()),
                Instant.parse(parts[5].trim()),
                parts[6]);
        transactions.add(tx);
        maxTx = Math.max(maxTx, id);
      }
    }
    this.nextTxId = maxTx + 1L;
  }

  /** Finds an account by account number. */
  public Optional<Account> findAccount(String accountNumber) {
    if (accountNumber == null) {
      return Optional.empty();
    }
    return Optional.ofNullable(accounts.get(accountNumber.trim()));
  }

  /** Updates an existing account and persists immediately. */
  public void saveAccount(Account updated) throws IOException {
    Objects.requireNonNull(updated, "updated must not be null");
    accounts.put(updated.accountNumber(), updated);
    persistAccounts();
  }

  /** Appends a transaction and persists {@code transactions.csv}. */
  public Transaction recordTransaction(
      String accountNumber, Transaction.Type type, long amount, long balanceAfter, String note)
      throws IOException {
    Transaction tx =
        new Transaction(
            nextTxId++,
            accountNumber,
            type,
            amount,
            balanceAfter,
            clock.instant(),
            note);
    transactions.add(tx);
    persistTransactions();
    return tx;
  }

  /** Computes total withdrawn today (in {@code clock.getZone()}) for {@code accountNumber}. */
  public long withdrawnToday(String accountNumber) {
    LocalDate today = LocalDate.now(clock);
    long sum = 0L;
    for (Transaction tx : transactions) {
      if (tx.accountNumber().equals(accountNumber)
          && tx.type() == Transaction.Type.WITHDRAWAL
          && LocalDate.ofInstant(tx.timestamp(), clock.getZone()).equals(today)) {
        sum += tx.amount();
      }
    }
    return sum;
  }

  /** Returns up to the last {@code limit} transactions for {@code accountNumber}, newest-first. */
  public List<Transaction> recentTransactions(String accountNumber, int limit) {
    List<Transaction> matching = new ArrayList<>();
    for (Transaction tx : transactions) {
      if (tx.accountNumber().equals(accountNumber)) {
        matching.add(tx);
      }
    }
    Collections.reverse(matching);
    if (matching.size() > limit) {
      return List.copyOf(matching.subList(0, limit));
    }
    return List.copyOf(matching);
  }

  private void loadOrSeedDefaults() throws IOException {
    if (!Files.exists(accountsPath)) {
      accounts.put("1001", new Account("1001", "Alex Mercer", "4321", 75_000L, false, 0));
      accounts.put("1002", new Account("1002", "Jordan Lee", "2468", 120_000L, false, 0));
      accounts.put("1003", new Account("1003", "Dana Patel", "1357", 35_000L, false, 0));
      persistAccounts();
    } else {
      reload();
    }
  }

  private void persistAccounts() throws IOException {
    Path parent = accountsPath.toAbsolutePath().getParent();
    if (parent != null) {
      Files.createDirectories(parent);
    }
    List<String> lines = new ArrayList<>(accounts.size() + 1);
    lines.add(ACCOUNTS_HEADER);
    for (Account acc : accounts.values()) {
      lines.add(
          acc.accountNumber()
              + ","
              + sanitizeComma(acc.holderName())
              + ","
              + acc.pin()
              + ","
              + acc.balance()
              + ","
              + acc.locked()
              + ","
              + acc.failedAttempts());
    }
    Files.write(accountsPath, lines, StandardCharsets.UTF_8);
  }

  private void persistTransactions() throws IOException {
    Path parent = transactionsPath.toAbsolutePath().getParent();
    if (parent != null) {
      Files.createDirectories(parent);
    }
    List<String> lines = new ArrayList<>(transactions.size() + 1);
    lines.add(TX_HEADER);
    for (Transaction tx : transactions) {
      lines.add(
          tx.id()
              + ","
              + tx.accountNumber()
              + ","
              + tx.type().name()
              + ","
              + tx.amount()
              + ","
              + tx.balanceAfter()
              + ","
              + tx.timestamp()
              + ","
              + sanitizeComma(tx.note()));
    }
    Files.write(transactionsPath, lines, StandardCharsets.UTF_8);
  }

  private static String sanitizeComma(String text) {
    return text.replace(",", " ").replace("\r", " ").replace("\n", " ").trim();
  }
}
