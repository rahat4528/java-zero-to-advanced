package dev.javaprojects.resumebuilder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ResumeBuilderTest {
  private static ResumeProfile sampleProfile() {
    return new ResumeProfile(
        new ResumeProfile.PersonalInfo(
            "José García",
            "Platform Architect — JVM",
            "jose.garcia@example.invalid",
            "+49-555-0100",
            "München / 東京",
            "https://example.invalid/jose"),
        "Systems builder specializing in deterministic testing.",
        List.of(
            new ResumeProfile.ExperienceItem(
                "Atlas Cloud",
                "Principal Engineer",
                "2021-04",
                "Present",
                List.of("Designed zero-downtime SQLite backup tooling."))),
        List.of(
            new ResumeProfile.EducationItem(
                "TU München", "M.Sc. Informatics", "2017", "2019")),
        List.of("Java 21", "SQL", "Architecture"),
        List.of(
            new ResumeProfile.ProjectItem(
                "DocCraft", "Template compiler", "https://example.invalid/doc")),
        List.of(
            new ResumeProfile.LanguageItem("Spanish", "Native"),
            new ResumeProfile.LanguageItem("German", "C1")));
  }

  @Test
  void testsGoldenOutputsAcrossMarkdownTextThreeHtmlTemplatesAndNonAsciiRoundTrip(
      @TempDir Path dir) {
    ResumeProfile original = sampleProfile();
    Path jsonFile = dir.resolve("jose_profile.json");
    ProfileStore.saveJson(original, jsonFile);
    ResumeProfile reloaded = ProfileStore.loadJson(jsonFile);
    assertEquals(original, reloaded);

    String expectedMd =
        """
        # José García
        *Platform Architect — JVM*
        jose.garcia@example.invalid | +49-555-0100 | München / 東京 | https://example.invalid/jose

        ## Summary
        Systems builder specializing in deterministic testing.

        ## Experience
        ### Principal Engineer — Atlas Cloud (2021-04 – Present)
        - Designed zero-downtime SQLite backup tooling.

        ## Education
        - **M.Sc. Informatics**, TU München (2017 – 2019)

        ## Skills
        Java 21, SQL, Architecture

        ## Projects
        - **DocCraft** (https://example.invalid/doc): Template compiler

        ## Languages
        Spanish (Native), German (C1)
        """;
    assertEquals(expectedMd, new MarkdownRenderer().render(reloaded));

    String expectedTxt =
        """
        José García
        Platform Architect — JVM
        jose.garcia@example.invalid | +49-555-0100 | München / 東京 | https://example.invalid/jose

        SUMMARY
        -------
        Systems builder specializing in deterministic testing.

        EXPERIENCE
        ----------
        Principal Engineer | Atlas Cloud (2021-04 - Present)
          * Designed zero-downtime SQLite backup tooling.

        EDUCATION
        ---------
        M.Sc. Informatics, TU München (2017 - 2019)

        SKILLS
        ------
        Java 21, SQL, Architecture

        PROJECTS
        --------
        - DocCraft [https://example.invalid/doc]: Template compiler

        LANGUAGES
        ---------
        Spanish (Native), German (C1)
        """;
    assertEquals(expectedTxt, new TextRenderer().render(reloaded));

    for (String tpl : List.of("classic", "modern", "compact")) {
      String html = new HtmlRenderer(tpl).render(reloaded);
      assertTrue(html.contains("data-template=\"" + tpl + "\""));
      assertTrue(html.contains("José García"));
      assertTrue(html.contains("München / 東京"));
    }

    assertThrows(ResumeException.class, () -> new HtmlRenderer("nonexistent"));
  }

  @Test
  void escapesXssScriptsOmitsOptionalSectionsCleanlyAndValidatesDatesAndBullets() {
    ResumeProfile xssAndMissing =
        new ResumeProfile(
            new ResumeProfile.PersonalInfo(
                "Mallory <script>alert(1)</script>", "", "", "", "", ""),
            "", // optional summary omitted
            List.of(
                new ResumeProfile.ExperienceItem(
                    "Corp <b>X</b>",
                    "Dev",
                    "2024-06",
                    "2023-01", // end before start!
                    List.of("X".repeat(205) + "<script>bad()</script>"))),
            List.of(),
            List.of(),
            List.of(), // optional projects omitted
            List.of()); // optional languages omitted

    String html = new HtmlRenderer("modern").render(xssAndMissing);
    assertFalse(html.contains("<script>"));
    assertFalse(html.contains("<b>X</b>"));
    assertTrue(html.contains("&lt;script&gt;alert(1)&lt;/script&gt;"));
    assertTrue(html.contains("Corp &lt;b&gt;X&lt;/b&gt;"));
    assertFalse(html.contains("<h2>Profile</h2>"));
    assertFalse(html.contains("<h2>Projects</h2>"));
    assertFalse(html.contains("<h2>Languages</h2>"));

    String md = new MarkdownRenderer().render(xssAndMissing);
    assertFalse(md.contains("## Summary"));
    assertFalse(md.contains("## Projects"));
    assertFalse(md.contains("## Languages"));

    List<String> warnings = Validator.validate(xssAndMissing);
    assertTrue(warnings.stream().anyMatch(w -> w.contains("Missing email")));
    assertTrue(warnings.stream().anyMatch(w -> w.contains("Missing professional summary")));
    assertTrue(warnings.stream().anyMatch(w -> w.contains("before start date")));
    assertTrue(warnings.stream().anyMatch(w -> w.contains("exceeds 200 chars")));
    assertTrue(warnings.stream().anyMatch(w -> w.contains("Missing education")));
    assertTrue(warnings.stream().anyMatch(w -> w.contains("Missing skills")));
  }
}
