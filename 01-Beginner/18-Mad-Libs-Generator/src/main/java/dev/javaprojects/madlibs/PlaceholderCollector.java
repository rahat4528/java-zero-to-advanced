package dev.javaprojects.madlibs;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Extracts ordered unique prompt slots with friendly descriptions from a {@link Template}. */
public final class PlaceholderCollector {
  private static final Map<String, String> FRIENDLY_PROMPTS =
      Map.ofEntries(
          Map.entry("adjective", "Enter an adjective (e.g. shiny, grumpy)"),
          Map.entry("noun", "Enter a singular noun (e.g. telescope, toaster)"),
          Map.entry("plural_noun", "Enter a plural noun (e.g. penguins, gears)"),
          Map.entry("verb", "Enter a base verb (e.g. sprint, decode)"),
          Map.entry("verb_past", "Enter a past-tense verb (e.g. vanished, sprinted)"),
          Map.entry("verb_ing", "Enter a verb ending in -ing (e.g. juggling)"),
          Map.entry("adverb", "Enter an adverb (e.g. quickly, dramatically)"),
          Map.entry("place", "Enter a place (e.g. Mars, the library)"),
          Map.entry("number", "Enter a number (e.g. 42)"),
          Map.entry("exclamation", "Enter an exclamation (e.g. Eureka, Whoa)"));

  private PlaceholderCollector() {}

  /** Collects distinct prompt slots in template order (indexed placeholders appear once). */
  public static List<PromptSlot> collect(Template template) {
    Objects.requireNonNull(template, "template must not be null");
    Map<String, PromptSlot> seen = new LinkedHashMap<>();
    for (Token token : template.tokens()) {
      if (token instanceof Token.PlaceholderToken ph && !seen.containsKey(ph.slotKey())) {
        String prompt = friendlyPromptFor(ph.type(), ph.indexed());
        seen.put(
            ph.slotKey(),
            new PromptSlot(ph.slotKey(), ph.rawName(), ph.type(), ph.indexed(), prompt));
      }
    }
    return List.copyOf(new ArrayList<>(seen.values()));
  }

  /** Builds a friendly prompt string for known or custom placeholder types. */
  public static String friendlyPromptFor(String type, boolean indexed) {
    String base = FRIENDLY_PROMPTS.get(type);
    if (base == null) {
      String readable = type.replace('_', ' ');
      base = "Enter a(n) " + readable;
    }
    return indexed ? base + " (reused)" : base;
  }

  /** Single prompt slot requiring one user input value. */
  public record PromptSlot(
      String slotKey, String rawName, String type, boolean indexed, String promptText) {}
}
