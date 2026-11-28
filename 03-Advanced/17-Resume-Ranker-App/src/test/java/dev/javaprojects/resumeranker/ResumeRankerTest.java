package dev.javaprojects.resumeranker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Deterministic tests for PDF extraction, synonyms, clock experience, weights, and --blind PII. */
final class ResumeRankerTest {

  @Test
  void weightsValidationSynonymsAndOverlappingExperienceWithInjectedClock() {
    assertThrows(RankerException.class, () -> new ScoringWeights(0.5, 0.5, 0.5, 0.0));
    assertThrows(RankerException.class, () -> new ScoringWeights(-0.1, 0.6, 0.3, 0.2));

    Clock clock2026 = Clock.fixed(Instant.parse("2026-06-01T00:00:00Z"), ZoneOffset.UTC);
    ExperienceExtractor extractor = new ExperienceExtractor(clock2026);
    // Overlapping intervals (Jan 2020 - Dec 2022) and (Jan 2021 - Dec 2023) should merge to ~4 yrs
    double merged = extractor.extractYears("Jan 2020 - Dec 2022\nJan 2021 - Dec 2023");
    assertEquals(4.0, merged, 0.15);

    // Clock advance changes "2024 - Present" deterministically
    Clock clock2028 = Clock.fixed(Instant.parse("2028-06-01T00:00:00Z"), ZoneOffset.UTC);
    double present2026 = extractor.extractYears("Jan 2024 - Present");
    double present2028 = new ExperienceExtractor(clock2028).extractYears("Jan 2024 - Present");
    assertEquals(2.0, present2028 - present2026, 0.1);
  }

  @Test
  void pdfExtractionSynonymCanonicalizationAndBlindPiiParity(@TempDir Path tempDir)
      throws IOException {
    Path pdf = tempDir.resolve("candidate.pdf");
    try (PDDocument doc = new PDDocument()) {
      PDPage page = new PDPage();
      doc.addPage(page);
      try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
        cs.beginText();
        cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
        cs.newLineAtOffset(50, 700);
        cs.showText("Jordan Doe | jordan@example.invalid | 555-234-5678");
        cs.newLineAtOffset(0, -18);
        cs.showText("2020 - Present: Built backend systems using Java, k8s, postgres, springboot.");
        cs.endText();
      }
      doc.save(pdf.toFile());
    }

    String extracted = ResumeParser.readDocumentText(pdf);
    String redacted = PiiRedactor.redact(extracted);
    assertFalse(redacted.contains("jordan@example.invalid"));
    assertFalse(redacted.contains("555-234-5678"));

    ResumeRanker ranker =
        new ResumeRanker(
            SkillTaxonomy.loadBundled(),
            ScoringWeights.loadBundled(),
            new ExperienceExtractor(Clock.fixed(Instant.parse("2026-06-01T00:00:00Z"), ZoneOffset.UTC)));
    ResumeRanker.JobSpec job =
        new ResumeRanker.JobSpec(
            "Backend",
            "Need Java, Kubernetes, PostgreSQL, and Spring Boot engineer.",
            4.0);

    var r1 =
        new ResumeRanker.ResumeDocument("with_pii", extracted);
    var r2 =
        new ResumeRanker.ResumeDocument(
            "different_pii",
            extracted
                .replace("Jordan Doe", "Taylor Smith")
                .replace("jordan@example.invalid", "taylor@other.invalid"));

    List<ResumeRanker.RankedCandidate> blindOut = ranker.rank(job, List.of(r1, r2), true);
    assertEquals(blindOut.get(0).finalScore(), blindOut.get(1).finalScore(), 1e-6);
    assertTrue(blindOut.get(0).matchedSkills().contains("kubernetes"));
    assertTrue(blindOut.get(0).matchedSkills().contains("postgresql"));
  }

  @Test
  void ranksBundledTwelveSampleResumesAccuratelyAcrossTwoJobSpecs() {
    Path samples = Path.of("samples");
    ResumeRanker ranker =
        new ResumeRanker(
            SkillTaxonomy.loadBundled(),
            ScoringWeights.loadBundled(),
            new ExperienceExtractor(Clock.fixed(Instant.parse("2026-06-01T00:00:00Z"), ZoneOffset.UTC)));

    List<ResumeRanker.ResumeDocument> twelveResumes =
        List.of(
            loadDoc(samples.resolve("resumes/01_alex_rivera_fict.txt")),
            loadDoc(samples.resolve("resumes/02_priya_nair_fict.txt")),
            loadDoc(samples.resolve("resumes/03_marcus_cole_fict.txt")),
            loadDoc(samples.resolve("resumes/04_elena_rostova_fict.txt")),
            loadDoc(samples.resolve("resumes/05_devon_brooks_fict.txt")),
            loadDoc(samples.resolve("resumes/06_hana_sato_fict.txt")),
            loadDoc(samples.resolve("resumes/07_liam_patel_fict.txt")),
            loadDoc(samples.resolve("resumes/08_nina_gomez_fict.txt")),
            loadDoc(samples.resolve("resumes/09_omar_farouk_fict.txt")),
            loadDoc(samples.resolve("resumes/10_chloe_bennett_fict.txt")),
            loadDoc(samples.resolve("resumes/11_tarik_mensah_fict.txt")),
            loadDoc(samples.resolve("resumes/12_sofia_lindqvist_fict.txt")));

    String backendJob = ResumeParser.readDocumentText(samples.resolve("jobs/senior-java-backend.txt"));
    List<ResumeRanker.RankedCandidate> backendRanked =
        ranker.rank(new ResumeRanker.JobSpec("Backend", backendJob, 4.0), twelveResumes, true);
    assertEquals(12, backendRanked.size());
    assertTrue(
        backendRanked.get(0).id().startsWith("01_") || backendRanked.get(0).id().startsWith("02_"));
    assertTrue(backendRanked.get(0).finalScore() > backendRanked.get(11).finalScore());

    String mlJob = ResumeParser.readDocumentText(samples.resolve("jobs/ml-platform-engineer.txt"));
    List<ResumeRanker.RankedCandidate> mlRanked =
        ranker.rank(new ResumeRanker.JobSpec("ML", mlJob, 3.0), twelveResumes, true);
    assertTrue(mlRanked.get(0).id().startsWith("03_") || mlRanked.get(0).id().startsWith("04_"));
  }

  private static ResumeRanker.ResumeDocument loadDoc(Path p) {
    return new ResumeRanker.ResumeDocument(p.getFileName().toString(), ResumeParser.readDocumentText(p));
  }
}
