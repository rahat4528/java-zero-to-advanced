package dev.javaprojects.quotes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class QuoteGeneratorTest {
  @Test
  void parsesValidAndMalformedLinesWithComments() {
    String raw =
        "# Comment line\n"
            + "\n"
            + "Focus|Anonymous|Finish what you start.\n"
            + "BadLineMissingPipes\n"
            + "Focus||Empty author.\n"
            + "Craft|Anonymous|Keep logic pure.\n";
    QuoteRepository.ParseResult result = QuoteRepository.parseText(raw);
    assertEquals(2, result.quotes().size());
    assertEquals(2, result.warnings().size());
    assertTrue(result.warnings().get(0).startsWith("Line 4:"));
    assertTrue(result.warnings().get(1).startsWith("Line 5:"));
  }

  @Test
  void shuffleBagEmitsEachQuoteOncePerCycleAndSeededSequenceIsDeterministic() {
    List<Quote> quotes =
        List.of(
            new Quote("Focus", "Anonymous", "One"),
            new Quote("Focus", "Anonymous", "Two"),
            new Quote("Craft", "Anonymous", "Three"),
            new Quote("Craft", "Anonymous", "Four"));

    ShuffleBag<Quote> bagA = new ShuffleBag<>(quotes, new Random(12345L));
    ShuffleBag<Quote> bagB = new ShuffleBag<>(quotes, new Random(12345L));

    List<Quote> cycle1 = new ArrayList<>();
    for (int i = 0; i < quotes.size(); i++) {
      Quote qA = bagA.next();
      Quote qB = bagB.next();
      assertEquals(qA, qB);
      cycle1.add(qA);
    }
    assertEquals(4, new HashSet<>(cycle1).size());
    assertEquals(0, bagA.remainingInCycle());

    Set<Quote> cycle2 = new HashSet<>();
    for (int i = 0; i < quotes.size(); i++) {
      cycle2.add(bagA.next());
    }
    assertEquals(4, cycle2.size());
  }

  @Test
  void handlesMissingAndEmptyFilesAndUnknownCategory(@TempDir Path dir) throws IOException {
    Path missing = dir.resolve("missing.txt");
    QuoteRepository missingRepo = new QuoteRepository(missing);
    assertTrue(missingRepo.allQuotes().isEmpty());
    assertTrue(missingRepo.byCategory("UnknownCategory").isEmpty());

    Path empty = dir.resolve("empty.txt");
    Files.writeString(empty, "# Only comments\n", StandardCharsets.UTF_8);
    QuoteRepository emptyRepo = new QuoteRepository(empty);
    assertTrue(emptyRepo.allQuotes().isEmpty());
    assertThrows(QuoteException.class, () -> new ShuffleBag<>(emptyRepo.allQuotes(), new Random()));
  }

  @Test
  void appendsValidatedQuoteAndRejectsDuplicates(@TempDir Path dir) throws IOException {
    Path file = dir.resolve("quotes.txt");
    QuoteRepository repo = new QuoteRepository(file);
    repo.addQuote("Learning", "Anonymous", "Measure before optimizing.");

    assertThrows(
        QuoteException.class,
        () -> repo.addQuote("Engineering", "Anonymous", "measure before optimizing."));

    QuoteRepository reloaded = new QuoteRepository(file);
    assertEquals(1, reloaded.allQuotes().size());
    assertEquals(1, reloaded.categoryCounts().get("Learning"));
  }

  @Test
  void bundledResourceHasAtLeastFortyQuotes(@TempDir Path dir) throws IOException {
    Path target = dir.resolve("quotes.txt");
    QuoteRepository repo = QuoteRepository.openWithBundledDefaults(target);
    assertTrue(repo.allQuotes().size() >= 40);
    assertTrue(repo.parseWarnings().isEmpty());
  }
}
