package dev.javaprojects.library;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LibraryTest {
  private static final String VALID_ISBN13 = "978-0-13-468599-1";
  private static final String VALID_ISBN10 = "0-201-63361-2";

  private static MutableClock clockAt(String isoDate) {
    return new MutableClock(LocalDate.parse(isoDate).atStartOfDay().toInstant(ZoneOffset.UTC));
  }

  @Test
  void validatesIsbn10AndIsbn13Checksums() {
    assertEquals("9780134685991", IsbnValidator.normalizeAndValidate(VALID_ISBN13));
    assertEquals("0201633612", IsbnValidator.normalizeAndValidate(VALID_ISBN10));
    assertTrue(IsbnValidator.isValidIsbn10("0306406152"));
    assertTrue(IsbnValidator.isValidIsbn10("048665088X"));
    assertThrows(LibraryException.class, () -> IsbnValidator.normalizeAndValidate("9780134685999"));
    assertThrows(LibraryException.class, () -> IsbnValidator.normalizeAndValidate("0201633619"));
    assertThrows(LibraryException.class, () -> IsbnValidator.normalizeAndValidate("12345"));
  }

  @Test
  void blocksIssueWhenZeroCopiesOrFourthLoanOrDuplicateBook(@TempDir Path dir) throws IOException {
    MutableClock clock = clockAt("2025-03-01");
    Library lib = new Library(dir, clock);
    Member m1 = lib.registerMember("Alex");
    Member m2 = lib.registerMember("Jordan");
    Book b1 = lib.addBook("Book One", "Author A", "9780134685991", 1);
    Book b2 = lib.addBook("Book Two", "Author B", "0201633612", 2);
    Book b3 = lib.addBook("Book Three", "Author C", "0306406152", 2);
    Book b4 = lib.addBook("Book Four", "Author D", "9780306406157", 2);

    lib.issueBook(b1.id(), m1.id());
    // 0 copies available
    assertThrows(LibraryException.class, () -> lib.issueBook(b1.id(), m2.id()));
    // Duplicate book to same member
    lib.issueBook(b2.id(), m1.id());
    assertThrows(LibraryException.class, () -> lib.issueBook(b2.id(), m1.id()));
    // 3rd loan ok, 4th loan blocked
    lib.issueBook(b3.id(), m1.id());
    assertThrows(LibraryException.class, () -> lib.issueBook(b4.id(), m1.id()));
  }

  @Test
  void returnThreeDaysLateChargesFifteenAndUnknownLoanRejected(@TempDir Path dir)
      throws IOException {
    MutableClock clock = clockAt("2025-05-01");
    Library lib = new Library(dir, clock);
    Member m = lib.registerMember("Dana");
    Book b = lib.addBook("Clean Code", "Robert Martin", "9780132350884", 1);

    Loan loan = lib.issueBook(b.id(), m.id());
    assertEquals(LocalDate.of(2025, 5, 15), loan.dueDate());

    clock.setDate(LocalDate.of(2025, 5, 18));
    assertEquals(1, lib.overdueLoans().size());

    Loan returned = lib.returnBook(loan.id());
    assertEquals(15L, returned.fineUnits());
    assertEquals(1, lib.allBooks().get(0).availableCopies());
    assertTrue(lib.overdueLoans().isEmpty());

    assertThrows(LibraryException.class, () -> lib.returnBook(999L));
    assertThrows(LibraryException.class, () -> lib.returnBook(loan.id()));
  }

  @Test
  void dueDateCrossesMonthAndLeapYearBoundaries(@TempDir Path dir) throws IOException {
    MutableClock leapClock = clockAt("2024-02-20");
    Library lib = new Library(dir, leapClock);
    Member m = lib.registerMember("Rafi");
    Book b1 = lib.addBook("Leap Year", "Author", "9780134685991", 2);
    Book b2 = lib.addBook("Non-Leap Year", "Author", "0201633612", 2);

    Loan leapLoan = lib.issueBook(b1.id(), m.id());
    assertEquals(LocalDate.of(2024, 3, 5), leapLoan.dueDate());

    leapClock.setDate(LocalDate.of(2025, 2, 20));
    Loan nonLeapLoan = lib.issueBook(b2.id(), m.id());
    assertEquals(LocalDate.of(2025, 3, 6), nonLeapLoan.dueDate());
  }

  @Test
  void persistenceRoundTripAndSearchWork(@TempDir Path dir) throws IOException {
    MutableClock clock = clockAt("2025-01-20");
    Library lib = new Library(dir, clock);
    Member m = lib.registerMember("Sam");
    Book b = lib.addBook("Effective Java, 3rd Ed", "Joshua Bloch", VALID_ISBN13, 3);
    Loan loan = lib.issueBook(b.id(), m.id());

    Library reloaded = new Library(dir, clock);
    assertEquals(1, reloaded.allBooks().size());
    assertEquals(2, reloaded.allBooks().get(0).availableCopies());
    assertEquals(1, reloaded.allMembers().size());
    assertEquals(1, reloaded.memberLoans(m.id()).size());
    assertEquals(loan.id(), reloaded.memberLoans(m.id()).get(0).id());
    assertEquals(1, reloaded.searchBooks("bloch").size());
    assertEquals(1, reloaded.searchBooks("978-0-13").size());
  }

  private static final class MutableClock extends Clock {
    private final AtomicReference<Instant> now;

    private MutableClock(Instant initial) {
      this.now = new AtomicReference<>(initial);
    }

    void setDate(LocalDate date) {
      now.set(date.atStartOfDay().toInstant(ZoneOffset.UTC));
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
      return now.get();
    }
  }
}
