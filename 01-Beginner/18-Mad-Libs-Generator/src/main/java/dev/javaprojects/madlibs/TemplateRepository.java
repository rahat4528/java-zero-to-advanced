package dev.javaprojects.madlibs;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** Loads template files and provides built-in word banks for {@code --random-fill} demos. */
public final class TemplateRepository {
  private static final List<String> BUNDLED_NAMES =
      List.of(
          "01_space_mission.txt",
          "02_code_debug.txt",
          "03_ocean_expedition.txt",
          "04_morning_bakery.txt",
          "05_time_machine.txt",
          "06_mountain_camp.txt");

  private static final Map<String, List<String>> WORD_BANK =
      Map.ofEntries(
          Map.entry("adjective", List.of("sparkling", "grumpy", "turbocharged", "curious")),
          Map.entry("noun", List.of("toaster", "compass", "keyboard", "lantern")),
          Map.entry("plural_noun", List.of("penguins", "widgets", "satellites", "pancakes")),
          Map.entry("verb", List.of("sprint", "refactor", "orbit", "sketch")),
          Map.entry("verb_past", List.of("sprinted", "whistled", "vanished", "bounced")),
          Map.entry("verb_ing", List.of("juggling", "debugging", "gliding", "humming")),
          Map.entry("adverb", List.of("dramatically", "calmly", "swiftly", "cheerfully")),
          Map.entry("place", List.of("Neptune", "the library", "Cloud Harbor", "Pine Valley")),
          Map.entry("number", List.of("7", "42", "19", "108")),
          Map.entry("exclamation", List.of("Eureka", "Gadzooks", "Aha", "Splendid")));

  private TemplateRepository() {}

  /** Loads templates from {@code templatesDir} if present, otherwise loads the 6 bundled files. */
  public static List<Template> loadTemplates(Path templatesDir) throws IOException {
    List<Template> templates = new ArrayList<>();
    if (templatesDir != null && Files.isDirectory(templatesDir)) {
      List<Path> files;
      try (var stream = Files.list(templatesDir)) {
        files =
            stream
                .filter(p -> p.getFileName().toString().endsWith(".txt"))
                .sorted(Comparator.comparing(p -> p.getFileName().toString()))
                .toList();
      }
      for (Path p : files) {
        String name = p.getFileName().toString();
        templates.add(Template.parse(name, Files.readString(p, StandardCharsets.UTF_8)));
      }
      if (!templates.isEmpty()) {
        return List.copyOf(templates);
      }
    }
    for (String fileName : BUNDLED_NAMES) {
      try (InputStream in =
          TemplateRepository.class.getResourceAsStream("/templates/" + fileName)) {
        if (in != null) {
          String raw = new String(in.readAllBytes(), StandardCharsets.UTF_8);
          templates.add(Template.parse(fileName, raw));
        }
      }
    }
    return List.copyOf(templates);
  }

  /** Fills all prompt slots using built-in sample word lists (supports unknown types safely). */
  public static Map<String, String> randomFill(
      List<PlaceholderCollector.PromptSlot> slots, Random random) {
    Map<String, String> answers = new LinkedHashMap<>();
    for (PlaceholderCollector.PromptSlot slot : slots) {
      List<String> pool = WORD_BANK.get(slot.type());
      if (pool != null && !pool.isEmpty()) {
        answers.put(slot.slotKey(), pool.get(random.nextInt(pool.size())));
      } else {
        answers.put(slot.slotKey(), "mystery-" + slot.type().replace('_', '-'));
      }
    }
    return Map.copyOf(answers);
  }
}
