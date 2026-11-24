package dev.javaprojects.contactsaver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ContactBookTest {
  @Test
  void csvRoundTripPreservesCommasQuotesAndNewlines(@TempDir Path tempDir) throws IOException {
    Path csv = tempDir.resolve("contacts.csv");
    ContactBook book = new ContactBook();
    book.add("Mercer, \"Alex\"\nJr.", "+1 (555) 123-4567", "alex@example.com", "Line1\nLine2");
    book.saveTo(csv);

    ContactBook.LoadResult loaded = ContactBook.loadFrom(csv);
    assertEquals(0, loaded.skippedLines());
    assertEquals(1, loaded.book().size());
    Contact c = loaded.book().listSortedByName().get(0);
    assertEquals("Mercer, \"Alex\"\nJr.", c.name());
    assertEquals("Line1\nLine2", c.note());
  }

  @Test
  void missingFileReturnsEmptyBook(@TempDir Path tempDir) throws IOException {
    ContactBook.LoadResult loaded = ContactBook.loadFrom(tempDir.resolve("nonexistent.csv"));
    assertEquals(0, loaded.book().size());
    assertEquals(0, loaded.skippedLines());
  }

  @Test
  void corruptLinesAreSkippedAndCounted(@TempDir Path tempDir) throws IOException {
    Path csv = tempDir.resolve("bad.csv");
    String raw =
        "id,name,phone,email,note\n"
            + "1,Alice,+1 555-0101,alice@example.com,ok\n"
            + "not_an_id,Bob,5550102,bob@example.com,bad id\n"
            + "2,Charlie,123,charlie@example.com,short phone\n"
            + "3,Dana,+44 20 7946 0958,dana@example.com,valid\n";
    Files.writeString(csv, raw, StandardCharsets.UTF_8);

    ContactBook.LoadResult loaded = ContactBook.loadFrom(csv);
    assertEquals(2, loaded.book().size());
    assertEquals(2, loaded.skippedLines());
    assertEquals(2, loaded.warnings().size());
  }

  @Test
  void detectsDuplicatePhoneNumbersAndIgnoresFormatting() {
    ContactBook book = new ContactBook();
    ContactBook.AddResult first = book.add("Alice", "+1 (555) 234-5678", "", "");
    assertFalse(first.duplicatePhoneWarning());

    ContactBook.AddResult second = book.add("Bob", "15552345678", "", "");
    assertTrue(second.duplicatePhoneWarning());
  }

  @Test
  void idsAreNeverReusedAfterDeleteAndEditKeepsId() {
    ContactBook book = new ContactBook();
    long id1 = book.add("Charlie", "5551112222", "", "").contact().id();
    long id2 = book.add("Alice", "5553334444", "", "").contact().id();
    assertEquals(1L, id1);
    assertEquals(2L, id2);

    assertTrue(book.delete(id2));
    long id3 = book.add("Bob", "5555556666", "", "").contact().id();
    assertEquals(3L, id3);

    Contact edited = book.edit(id1, "Charlie Updated", "5551112222", "c@example.com", "VIP")
        .contact();
    assertEquals(id1, edited.id());
    assertEquals("Charlie Updated", book.findById(id1).orElseThrow().name());
  }

  @Test
  void sortedListingSearchAndValidationWork() {
    ContactBook book = new ContactBook();
    book.add("Zara", "555-123-4567", "zara@mail.org", "");
    book.add("amber", "555-987-6543", "amber@work.net", "");

    List<Contact> sorted = book.listSortedByName();
    assertEquals("amber", sorted.get(0).name());
    assertEquals("Zara", sorted.get(1).name());

    assertEquals(1, book.search("WORK.NET").size());
    assertEquals(1, book.search("987").size());

    assertThrows(ContactValidationException.class, () -> book.add("Bad", "123", "", ""));
    assertThrows(
        ContactValidationException.class, () -> book.add("Bad", "555-123-4567", "bad-email", ""));
  }
}
