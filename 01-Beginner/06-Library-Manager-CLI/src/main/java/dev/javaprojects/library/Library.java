package dev.javaprojects.library;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Core library circulation service enforcing loan limits, duplicate checks, 14-day due dates, and
 * late-return fines using an injected {@link Clock}.
 */
public final class Library {
  /** Maximum active loans permitted per member. */
  public static final int MAX_ACTIVE_LOANS = 3;

  /** Standard loan period in days. */
  public static final int LOAN_DAYS = 14;

  /** Late fee charged per day past the due date. */
  public static final long FINE_PER_DAY = 5L;

  private final BookRepository bookRepo;
  private final MemberRepository memberRepo;
  private final LoanRepository loanRepo;
  private final Clock clock;

  private final Map<Long, Book> books = new LinkedHashMap<>();
  private final Map<Long, Member> members = new LinkedHashMap<>();
  private final Map<Long, Loan> loans = new LinkedHashMap<>();
  private long nextBookId = 1L;
  private long nextMemberId = 1L;
  private long nextLoanId = 1L;

  /** Creates a library wired to repositories in {@code dataDir} and an injected {@link Clock}. */
  public Library(Path dataDir, Clock clock) throws IOException {
    Objects.requireNonNull(dataDir, "dataDir must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.bookRepo = new BookRepository(dataDir.resolve("books.csv"));
    this.memberRepo = new MemberRepository(dataDir.resolve("members.csv"));
    this.loanRepo = new LoanRepository(dataDir.resolve("loans.csv"));
    reload();
  }

  /** Reloads books, members, and loans from CSV files. */
  public void reload() throws IOException {
    books.clear();
    members.clear();
    loans.clear();
    long maxBook = 0L;
    for (Book b : bookRepo.loadAll()) {
      books.put(b.id(), b);
      maxBook = Math.max(maxBook, b.id());
    }
    long maxMember = 0L;
    for (Member m : memberRepo.loadAll()) {
      members.put(m.id(), m);
      maxMember = Math.max(maxMember, m.id());
    }
    long maxLoan = 0L;
    for (Loan l : loanRepo.loadAll()) {
      loans.put(l.id(), l);
      maxLoan = Math.max(maxLoan, l.id());
    }
    this.nextBookId = maxBook + 1L;
    this.nextMemberId = maxMember + 1L;
    this.nextLoanId = maxLoan + 1L;
  }

  /** Adds a new book to the catalog and persists changes. */
  public Book addBook(String title, String author, String isbn, int copies) throws IOException {
    Book book = new Book(nextBookId++, title, author, isbn, copies, copies);
    books.put(book.id(), book);
    bookRepo.saveAll(List.copyOf(books.values()));
    return book;
  }

  /** Registers a new library member and persists changes. */
  public Member registerMember(String name) throws IOException {
    Member member = new Member(nextMemberId++, name);
    members.put(member.id(), member);
    memberRepo.saveAll(List.copyOf(members.values()));
    return member;
  }

  /** Issues one copy of {@code bookId} to {@code memberId} for 14 days. */
  public Loan issueBook(long bookId, long memberId) throws IOException {
    Book book = books.get(bookId);
    if (book == null) {
      throw new LibraryException("Unknown book id: " + bookId);
    }
    Member member = members.get(memberId);
    if (member == null) {
      throw new LibraryException("Unknown member id: " + memberId);
    }
    if (book.availableCopies() <= 0) {
      throw new LibraryException("No copies available for book '" + book.title() + "'");
    }

    int activeCount = 0;
    for (Loan loan : loans.values()) {
      if (loan.isActive() && loan.memberId() == member.id()) {
        if (loan.bookId() == book.id()) {
          throw new LibraryException(
              "Member #" + member.id() + " already has an active loan for '" + book.title() + "'");
        }
        activeCount++;
      }
    }
    if (activeCount >= MAX_ACTIVE_LOANS) {
      throw new LibraryException(
          "Member #" + member.id() + " reached maximum of " + MAX_ACTIVE_LOANS + " active loans");
    }

    LocalDate today = LocalDate.now(clock);
    LocalDate dueDate = today.plusDays(LOAN_DAYS);
    Loan loan = new Loan(nextLoanId++, book.id(), member.id(), today, dueDate, null, 0L);
    books.put(book.id(), book.withAvailableCopies(book.availableCopies() - 1));
    loans.put(loan.id(), loan);
    saveAll();
    return loan;
  }

  /** Returns an active loan, calculating any overdue fine at 5 units per late day. */
  public Loan returnBook(long loanId) throws IOException {
    Loan existing = loans.get(loanId);
    if (existing == null) {
      throw new LibraryException("Unknown loan id: " + loanId);
    }
    if (!existing.isActive()) {
      throw new LibraryException("Loan #" + loanId + " was already returned");
    }
    Book book = books.get(existing.bookId());
    if (book == null) {
      throw new LibraryException("Associated book id missing: " + existing.bookId());
    }

    LocalDate today = LocalDate.now(clock);
    long lateDays = Math.max(0L, ChronoUnit.DAYS.between(existing.dueDate(), today));
    long fine = lateDays * FINE_PER_DAY;
    Loan returned =
        new Loan(
            existing.id(),
            existing.bookId(),
            existing.memberId(),
            existing.issueDate(),
            existing.dueDate(),
            today,
            fine);
    loans.put(returned.id(), returned);
    books.put(book.id(), book.withAvailableCopies(book.availableCopies() + 1));
    saveAll();
    return returned;
  }

  /** Searches books by title, author, or ISBN (case-insensitive, ignores ISBN dashes). */
  public List<Book> searchBooks(String query) {
    Objects.requireNonNull(query, "query must not be null");
    String needle = query.trim().toLowerCase(Locale.ROOT);
    String normalizedNeedle = needle.replace("-", "").replace(" ", "");
    if (needle.isEmpty()) {
      return List.copyOf(books.values());
    }
    List<Book> matches = new ArrayList<>();
    for (Book book : books.values()) {
      if (book.title().toLowerCase(Locale.ROOT).contains(needle)
          || book.author().toLowerCase(Locale.ROOT).contains(needle)
          || book.isbn().toLowerCase(Locale.ROOT).contains(normalizedNeedle)) {
        matches.add(book);
      }
    }
    return List.copyOf(matches);
  }

  /** Lists all active loans that are currently overdue according to the clock. */
  public List<Loan> overdueLoans() {
    LocalDate today = LocalDate.now(clock);
    List<Loan> overdue = new ArrayList<>();
    for (Loan loan : loans.values()) {
      if (loan.isOverdue(today)) {
        overdue.add(loan);
      }
    }
    return List.copyOf(overdue);
  }

  /** Lists all loans (active and returned) belonging to {@code memberId}. */
  public List<Loan> memberLoans(long memberId) {
    if (!members.containsKey(memberId)) {
      throw new LibraryException("Unknown member id: " + memberId);
    }
    List<Loan> list = new ArrayList<>();
    for (Loan loan : loans.values()) {
      if (loan.memberId() == memberId) {
        list.add(loan);
      }
    }
    return List.copyOf(list);
  }

  /** Returns all catalog books. */
  public List<Book> allBooks() {
    return List.copyOf(books.values());
  }

  /** Returns all registered members. */
  public List<Member> allMembers() {
    return List.copyOf(members.values());
  }

  private void saveAll() throws IOException {
    bookRepo.saveAll(List.copyOf(books.values()));
    memberRepo.saveAll(List.copyOf(members.values()));
    loanRepo.saveAll(List.copyOf(loans.values()));
  }
}
