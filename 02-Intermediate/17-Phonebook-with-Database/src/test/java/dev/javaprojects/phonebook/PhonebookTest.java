package dev.javaprojects.phonebook;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PhonebookTest {
  private static final Clock FIXED_CLOCK =
      Clock.fixed(Instant.parse("2026-11-26T10:00:00Z"), ZoneOffset.UTC);

  @Test
  void phoneNormalizerHandlesInternationalAndLocalFormats() {
    assertEquals("+15550100", PhoneNormalizer.normalize("+1 (555) 010-0", "44"));
    assertEquals("+447911123456", PhoneNormalizer.normalize("00 44 7911 123456", "1"));
    assertEquals("+8801711001122", PhoneNormalizer.normalize("01711-001122", "880"));
    assertEquals("+14155550199", PhoneNormalizer.normalize("415-555-0199", "1"));
    assertThrows(PhonebookException.class, () -> PhoneNormalizer.normalize("123-abc", "1"));
    assertThrows(PhonebookException.class, () -> PhoneNormalizer.normalize("12", "1"));
  }

  @Test
  void vcardRoundTripHandlesCommasSemicolonsUtf8AndFoldedLines() {
    String longNote =
        "Line 1\nSemicolon; Comma, café résumé and an intentionally long note line exceeding "
            + "seventy-five characters to verify RFC 2426 vCard 3.0 folding.";
    Contact sample =
        new Contact(
            1L,
            "Dr. Nadia Álvarez, PhD; Lead",
            "Nadia",
            "Nordic; Tech, GmbH",
            longNote,
            false,
            false,
            FIXED_CLOCK.instant(),
            FIXED_CLOCK.instant(),
            List.of(
                new Contact.LabeledValue("mobile", "+49 170 1234567", "+491701234567"),
                new Contact.LabeledValue("work", "+49 30 7654321", "+49307654321")),
            List.of(new Contact.LabeledValue("work", "nadia@nordic.example", "nadia@nordic.example")),
            List.of("Engineering", "VIP, Core"));

    String exported = VCardCodec.exportContacts(List.of(sample));
    assertTrue(exported.contains("\r\n "));
    for (String line : exported.split("\r\n")) {
      assertTrue(line.length() <= 75, "Line exceeded 75 chars: " + line);
    }

    List<Contact.Draft> imported = VCardCodec.importDrafts(exported, "49");
    assertEquals(1, imported.size());
    Contact.Draft roundTripped = imported.get(0);
    assertEquals("Dr. Nadia Álvarez, PhD; Lead", roundTripped.fullName());
    assertEquals("Nordic; Tech, GmbH", roundTripped.company());
    assertEquals(longNote, roundTripped.note());
    assertEquals(2, roundTripped.phones().size());
    assertEquals("VIP, Core", roundTripped.groups().get(1));
  }

  @Test
  void mergeKeepsAllUniqueNumbersEmailsAndGroups(@TempDir Path tempDir) {
    Database db = new Database(tempDir.resolve("merge.db"));
    ContactRepository repo = new ContactRepository(db, FIXED_CLOCK, "1");

    Contact first =
        repo.create(
            new Contact.Draft(
                "Alice Bennett",
                "",
                "Acme Labs",
                "Primary contact",
                false,
                List.of(
                    new Contact.LabeledValue("mobile", "555-0101", "+15550101"),
                    new Contact.LabeledValue("home", "555-0102", "+15550102")),
                List.of(new Contact.LabeledValue("work", "alice@acme.example", "alice@acme.example")),
                List.of("Work")));

    Contact duplicate =
        repo.create(
            new Contact.Draft(
                "Alice B.",
                "Ali",
                "",
                "Added at conference",
                true,
                List.of(
                    new Contact.LabeledValue("cell", "+1 555 0101", "+15550101"),
                    new Contact.LabeledValue("office", "555-0199", "+15550199")),
                List.of(
                    new Contact.LabeledValue("personal", "ali@home.example", "ali@home.example")),
                List.of("Conference")));

    List<List<Contact>> clusters = repo.findDuplicateClusters();
    assertEquals(1, clusters.size());
    assertEquals(2, clusters.get(0).size());

    Contact merged = repo.mergeContacts(first.id(), duplicate.id());
    assertTrue(merged.favorite());
    assertEquals("Ali", merged.nickname());
    assertEquals("Acme Labs", merged.company());
    assertEquals(3, merged.phones().size());
    assertEquals(2, merged.emails().size());
    assertEquals(List.of("Conference", "Work"), merged.groups());
    assertTrue(repo.findById(duplicate.id()).isEmpty());
    assertTrue(repo.findDuplicateClusters().isEmpty());
  }

  @Test
  void softDeleteUndoPaginationSearchSqlInjectionAndCmdModeWork(@TempDir Path tempDir) {
    Database db = new Database(tempDir.resolve("ops.db"));
    ContactRepository repo = new ContactRepository(db, FIXED_CLOCK, "1");

    String injectionName = "Bob'; DROP TABLE contacts;--";
    Contact bobby =
        repo.create(
            new Contact.Draft(
                injectionName,
                "Bobby",
                "SecCorp",
                "",
                false,
                List.of(new Contact.LabeledValue("work", "(212) 555-0144", "+12125550144")),
                List.of(),
                List.of("Security")));
    Contact carol =
        repo.create(
            new Contact.Draft(
                "Carol Danvers",
                "",
                "Aero",
                "",
                true,
                List.of(new Contact.LabeledValue("mobile", "212-555-0188", "+12125550188")),
                List.of(),
                List.of("VIP")));

    assertEquals(2, repo.countActive());
    assertEquals(1, repo.search("DROP TABLE").size());
    assertEquals(bobby.id(), repo.search("2125550144").get(0).id());
    assertEquals(1, repo.findByGroup("VIP").size());

    assertEquals(1, repo.list("name", 1, 1).size());
    assertEquals(carol.fullName(), repo.list("favorites", 1, 10).get(0).fullName());

    assertTrue(repo.softDelete(bobby.id()));
    assertEquals(1, repo.countActive());
    assertEquals(0, repo.search("DROP TABLE").size());

    Contact restored = repo.undoLastDelete().orElseThrow();
    assertEquals(bobby.id(), restored.id());
    assertEquals(2, repo.countActive());

    StringWriter out = new StringWriter();
    Menu menu = new Menu(repo, "1", new PrintWriter(out));
    menu.executeCommand("search \"2125550188\"");
    assertTrue(out.toString().contains("Carol Danvers"));
  }

  @Test
  void schemaMigrationV1ToV2PreservesExistingContactsAndUpdatesVersion(@TempDir Path tempDir)
      throws Exception {
    Path dbPath = tempDir.resolve("migrate.db");
    Database.initializeV1SchemaOnly(dbPath);
    try (Connection conn = DriverManager.getConnection("jdbc:sqlite:" + dbPath);
        Statement stmt = conn.createStatement()) {
      stmt.execute(
          """
          INSERT INTO contacts (full_name, company, note, favorite, deleted, created_at)
          VALUES ('Legacy User', 'OldCo', 'Keep me', 1, 0, '2025-01-01T00:00:00Z')
          """);
      stmt.execute(
          """
          INSERT INTO phones (contact_id, label, number, normalized)
          VALUES (1, 'home', '555-0111', '+15550111')
          """);
    }

    Database upgraded = new Database(dbPath);
    assertEquals(Database.CURRENT_VERSION, upgraded.schemaVersion());
    ContactRepository repo = new ContactRepository(upgraded, FIXED_CLOCK, "1");
    Contact legacy = repo.findById(1L).orElseThrow();
    assertEquals("Legacy User", legacy.fullName());
    assertEquals("", legacy.nickname());
    assertEquals("2025-01-01T00:00:00Z", legacy.updatedAt().toString());
  }

  @Test
  void csvRoundTripAndBatchImportTenThousandContactsInOneTransaction(@TempDir Path tempDir) {
    Database db = new Database(tempDir.resolve("bulk.db"));
    ContactRepository repo = new ContactRepository(db, FIXED_CLOCK, "1");

    List<Contact.Draft> batch = new ArrayList<>(10_000);
    for (int index = 0; index < 10_000; index++) {
      String num = String.format("555%07d", index);
      batch.add(
          new Contact.Draft(
              "Contact " + index,
              "",
              "Org " + (index % 25),
              "Batch note",
              index % 10 == 0,
              List.of(new Contact.LabeledValue("mobile", num, "+1" + num)),
              List.of(
                  new Contact.LabeledValue(
                      "work", "u" + index + "@example.com", "u" + index + "@example.com")),
              List.of("Batch" + (index % 5))));
    }

    long startNs = System.nanoTime();
    int inserted = repo.importBatch(batch);
    long elapsedMs = (System.nanoTime() - startNs) / 1_000_000L;

    assertEquals(10_000, inserted);
    assertEquals(10_000, repo.countActive());
    assertTrue(elapsedMs < 15_000, "10k batch insert took too long: " + elapsedMs + " ms");

    List<Contact> page = repo.list("name", 1, 5);
    String csv = CsvCodec.exportCsv(page);
    List<Contact.Draft> reparsed = CsvCodec.importCsv(csv, "1");
    assertEquals(5, reparsed.size());
    assertFalse(reparsed.get(0).phones().isEmpty());
  }
}
