package dev.javaprojects.madlibs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MadLibsTest {
  @Test
  void handlesEscapedBracesRepeatedIndexedPlaceholdersAndNoPlaceholders() {
    Template tpl =
        Template.parse(
            "demo",
            "Hello {noun#1}! Welcome to {{MadLibs}}! Again, {noun#1} meets {noun}.");
    List<PlaceholderCollector.PromptSlot> slots = PlaceholderCollector.collect(tpl);
    assertEquals(2, slots.size()); // noun#1 appears once, separate unindexed noun appears once

    String story =
        Renderer.render(
            tpl, Map.of(slots.get(0).slotKey(), "Astro", slots.get(1).slotKey(), "Comet"));
    assertEquals("Hello Astro! Welcome to {MadLibs}! Again, Astro meets Comet.", story);

    Template plain = Template.parse("plain", "Just plain story text.");
    assertTrue(PlaceholderCollector.collect(plain).isEmpty());
    assertEquals("Just plain story text.", Renderer.render(plain, Map.of()));
  }

  @Test
  void rejectsUnmatchedBraceWithLineNumberAndRejectsEmptyAnswers() {
    TemplateParseException lineErr =
        assertThrows(
            TemplateParseException.class,
            () -> Template.parse("bad", "Line one ok.\nLine two {unclosed\nLine three."));
    assertTrue(lineErr.getMessage().contains("Line 2:"));

    Template simple = Template.parse("simple", "A {noun} fell.");
    List<PlaceholderCollector.PromptSlot> slots = PlaceholderCollector.collect(simple);
    assertThrows(
        TemplateParseException.class,
        () -> Renderer.render(simple, Map.of(slots.get(0).slotKey(), "   ")));
    assertThrows(TemplateParseException.class, () -> Renderer.validateAnswer("  "));
  }

  @Test
  void handlesUnknownPlaceholderTypesAndSixBundledTemplates(@TempDir Path dir) throws IOException {
    Template custom = Template.parse("custom", "Found a {cosmic_pickle}!");
    List<PlaceholderCollector.PromptSlot> slots = PlaceholderCollector.collect(custom);
    assertTrue(slots.get(0).promptText().contains("cosmic pickle"));
    Map<String, String> filled = TemplateRepository.randomFill(slots, new Random(5L));
    assertTrue(Renderer.render(custom, filled).contains("mystery-cosmic-pickle"));

    List<Template> bundled = TemplateRepository.loadTemplates(dir.resolve("missing_templates"));
    assertEquals(6, bundled.size());
    for (Template t : bundled) {
      List<PlaceholderCollector.PromptSlot> s = PlaceholderCollector.collect(t);
      String story = Renderer.render(t, TemplateRepository.randomFill(s, new Random(1L)));
      Path saved = Renderer.saveStory(dir.resolve("stories"), t.name(), story, Instant.EPOCH);
      assertTrue(saved.toFile().exists());
    }
  }
}
