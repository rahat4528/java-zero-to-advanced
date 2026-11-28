package dev.javaprojects.resumeranker;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/** Skill synonym canonicalizer and domain weight table backed by {@code skills.json}. */
public final class SkillTaxonomy {
  private static final ObjectMapper MAPPER = new ObjectMapper();

  private final Map<String, String> synonyms;
  private final Map<String, Double> weights;

  /** Serializable JSON schema for {@code skills.json}. */
  public record TaxonomyConfig(Map<String, String> synonyms, Map<String, Double> weights) {}

  /** Builds an immutable canonical skill taxonomy. */
  public SkillTaxonomy(Map<String, String> synonyms, Map<String, Double> weights) {
    Map<String, String> cleanSyn = new HashMap<>();
    if (synonyms != null) {
      synonyms.forEach(
          (k, v) -> cleanSyn.put(k.trim().toLowerCase(Locale.ROOT), v.trim().toLowerCase(Locale.ROOT)));
    }
    Map<String, Double> cleanWeights = new HashMap<>();
    if (weights != null) {
      weights.forEach((k, v) -> cleanWeights.put(k.trim().toLowerCase(Locale.ROOT), v));
    }
    this.synonyms = Map.copyOf(cleanSyn);
    this.weights = Map.copyOf(cleanWeights);
  }

  /** Loads custom taxonomy from {@code path}. */
  public static SkillTaxonomy load(Path path) {
    Objects.requireNonNull(path, "path");
    try {
      TaxonomyConfig cfg =
          MAPPER.readValue(Files.readString(path, StandardCharsets.UTF_8), TaxonomyConfig.class);
      return new SkillTaxonomy(cfg.synonyms(), cfg.weights());
    } catch (IOException ex) {
      throw new RankerException(2, "Invalid skills JSON file: " + path, ex);
    }
  }

  /** Loads bundled {@code /skills.json} taxonomy cleanly. */
  public static SkillTaxonomy loadBundled() {
    try (InputStream in = SkillTaxonomy.class.getResourceAsStream("/skills.json")) {
      if (in == null) {
        throw new RankerException(1, "Bundled /skills.json missing.");
      }
      TaxonomyConfig cfg = MAPPER.readValue(in, TaxonomyConfig.class);
      return new SkillTaxonomy(cfg.synonyms(), cfg.weights());
    } catch (IOException ex) {
      throw new RankerException(1, "Failed parsing bundled /skills.json", ex);
    }
  }

  /** Maps any unigram or bigram skill alias cleanly to its canonical skill token. */
  public String canonicalize(String term) {
    String norm = term.trim().toLowerCase(Locale.ROOT);
    return synonyms.getOrDefault(norm, norm);
  }

  /** Returns domain importance weight for a canonical skill (default {@code 1.0}). */
  public double weightOf(String canonicalSkill) {
    return weights.getOrDefault(canonicalSkill.toLowerCase(Locale.ROOT), 1.0);
  }
}
