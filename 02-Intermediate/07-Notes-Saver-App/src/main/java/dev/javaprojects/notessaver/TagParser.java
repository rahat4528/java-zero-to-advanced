package dev.javaprojects.notessaver;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Parses, trims, and case-insensitively deduplicates comma-separated tag strings. */
public final class TagParser {
  private TagParser() {}

  /**
   * Parses comma-separated tags, trimming whitespace, ignoring empties, and removing
   * case-insensitive duplicates while preserving first-seen order and casing.
   */
  public static List<String> parse(String rawCsv) {
    if (rawCsv == null || rawCsv.isBlank()) {
      return List.of();
    }
    Map<String, String> seen = new LinkedHashMap<>();
    for (String part : rawCsv.split(",")) {
      String clean = part.trim();
      if (!clean.isEmpty()) {
        seen.putIfAbsent(clean.toLowerCase(Locale.ROOT), clean);
      }
    }
    return List.copyOf(new ArrayList<>(seen.values()));
  }

  /** Formats normalized tag list back into a comma-separated string. */
  public static String join(List<String> tags) {
    return tags == null || tags.isEmpty() ? "" : String.join(", ", tags);
  }
}
