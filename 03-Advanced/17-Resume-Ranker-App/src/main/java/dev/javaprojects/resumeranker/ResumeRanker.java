package dev.javaprojects.resumeranker;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Ranks resumes against a job description using unigrams/bigrams, synonyms, TF-IDF cosine, and exp. */
public final class ResumeRanker {

  /** Input resume document before optional PII stripping. */
  public record ResumeDocument(String id, String rawText) {}

  /** Parsed target job specification. */
  public record JobSpec(String title, String descriptionText, double minRequiredYears) {}

  /** Explainable per-candidate score breakdown. */
  public record RankedCandidate(
      String id,
      double finalScore,
      double skillCoverageScore,
      double tfidfCosineScore,
      double experienceScore,
      double bigramBonusScore,
      double extractedYears,
      List<String> matchedSkills,
      List<String> missingSkills) {}

  private static final Pattern TOKEN_PATTERN = Pattern.compile("[a-zA-Z0-9][a-zA-Z0-9+#./-]*");
  private static final Set<String> STOPWORDS =
      Set.of(
          "and", "the", "for", "with", "that", "this", "from", "into", "your", "our", "are",
          "was", "were", "have", "has", "had", "you", "will", "can", "all", "not", "but", "who");

  private final SkillTaxonomy taxonomy;
  private final ScoringWeights weights;
  private final ExperienceExtractor experienceExtractor;

  /** Constructs a ranker bound to validated weights, skill taxonomy, and clock-driven exp parser. */
  public ResumeRanker(
      SkillTaxonomy taxonomy, ScoringWeights weights, ExperienceExtractor experienceExtractor) {
    this.taxonomy = Objects.requireNonNull(taxonomy, "taxonomy");
    this.weights = Objects.requireNonNull(weights, "weights");
    this.experienceExtractor = Objects.requireNonNull(experienceExtractor, "experienceExtractor");
  }

  /** Ranks all candidate resumes deterministically; {@code blindMode} strips PII before scoring. */
  public List<RankedCandidate> rank(
      JobSpec job, List<ResumeDocument> candidates, boolean blindMode) {
    Objects.requireNonNull(job, "job");
    Objects.requireNonNull(candidates, "candidates");
    if (candidates.isEmpty()) {
      return List.of();
    }

    TokenFeatures jobFeat = extractFeatures(job.descriptionText());
    List<TokenFeatures> docFeats = new ArrayList<>(candidates.size());
    List<Double> yearsList = new ArrayList<>(candidates.size());
    for (ResumeDocument doc : candidates) {
      String text = blindMode ? PiiRedactor.redact(doc.rawText()) : doc.rawText();
      docFeats.add(extractFeatures(text));
      yearsList.add(experienceExtractor.extractYears(text));
    }

    // Corpus IDF over job + all candidate unigrams/bigrams
    int totalDocs = candidates.size() + 1;
    Map<String, Integer> df = new HashMap<>();
    addDocFreqs(df, jobFeat.termCounts().keySet());
    for (TokenFeatures tf : docFeats) {
      addDocFreqs(df, tf.termCounts().keySet());
    }
    Map<String, Double> jobVec = buildTfIdfVector(jobFeat.termCounts(), df, totalDocs);

    List<RankedCandidate> ranked = new ArrayList<>(candidates.size());
    for (int i = 0; i < candidates.size(); i++) {
      ResumeDocument cand = candidates.get(i);
      TokenFeatures cf = docFeats.get(i);
      double years = yearsList.get(i);

      Map<String, Double> candVec = buildTfIdfVector(cf.termCounts(), df, totalDocs);
      double cosine = cosine(jobVec, candVec);
      double skillScore = computeSkillCoverage(jobFeat.canonicalTerms(), cf.canonicalTerms());
      double expScore =
          job.minRequiredYears() <= 0.0
              ? 1.0
              : Math.min(1.0, years / job.minRequiredYears());
      double bigramScore = computeBigramOverlap(jobFeat.bigrams(), cf.bigrams());

      double totalScore =
          weights.skillCoverageWeight() * skillScore
              + weights.tfidfCosineWeight() * cosine
              + weights.experienceWeight() * expScore
              + weights.bigramBonusWeight() * bigramScore;

      List<String> matched = new ArrayList<>();
      List<String> missing = new ArrayList<>();
      for (String req : jobFeat.canonicalTerms()) {
        if (taxonomy.weightOf(req) > 1.0 || jobFeat.bigrams().contains(req)) {
          if (cf.canonicalTerms().contains(req)) {
            matched.add(req);
          } else {
            missing.add(req);
          }
        }
      }

      ranked.add(
          new RankedCandidate(
              cand.id(),
              totalScore,
              skillScore,
              cosine,
              expScore,
              bigramScore,
              years,
              List.copyOf(matched),
              List.copyOf(missing)));
    }

    ranked.sort(
        Comparator.comparingDouble(RankedCandidate::finalScore)
            .reversed()
            .thenComparing(RankedCandidate::id));
    return List.copyOf(ranked);
  }

  private TokenFeatures extractFeatures(String rawText) {
    List<String> rawUnigrams = new ArrayList<>();
    Matcher m = TOKEN_PATTERN.matcher(rawText);
    while (m.find()) {
      String tok = m.group().toLowerCase(Locale.ROOT);
      if (tok.length() >= 2 && !STOPWORDS.contains(tok)) {
        rawUnigrams.add(tok);
      }
    }

    Map<String, Integer> counts = new HashMap<>();
    Set<String> canonicalAll = new LinkedHashSet<>();
    Set<String> bigrams = new LinkedHashSet<>();

    for (String u : rawUnigrams) {
      String c = taxonomy.canonicalize(u);
      counts.merge(c, 1, Integer::sum);
      canonicalAll.add(c);
    }
    for (int i = 1; i < rawUnigrams.size(); i++) {
      String rawBg = rawUnigrams.get(i - 1) + " " + rawUnigrams.get(i);
      String canonBg = taxonomy.canonicalize(rawBg);
      bigrams.add(canonBg);
      counts.merge(canonBg, 1, Integer::sum);
      canonicalAll.add(canonBg);
    }
    return new TokenFeatures(counts, canonicalAll, bigrams);
  }

  private double computeSkillCoverage(Set<String> jobTerms, Set<String> candTerms) {
    double totalWeight = 0.0;
    double matchedWeight = 0.0;
    for (String term : jobTerms) {
      double w = taxonomy.weightOf(term);
      if (w > 1.0) {
        totalWeight += w;
        if (candTerms.contains(term)) {
          matchedWeight += w;
        }
      }
    }
    if (totalWeight == 0.0) {
      return computeSetOverlap(jobTerms, candTerms);
    }
    return matchedWeight / totalWeight;
  }

  private static double computeSetOverlap(Set<String> expected, Set<String> actual) {
    if (expected.isEmpty()) {
      return 0.0;
    }
    int hits = 0;
    for (String e : expected) {
      if (actual.contains(e)) {
        hits++;
      }
    }
    return (double) hits / expected.size();
  }

  private static double computeBigramOverlap(Set<String> jobBigrams, Set<String> candBigrams) {
    if (jobBigrams.isEmpty()) {
      return 0.0;
    }
    int hits = 0;
    for (String b : jobBigrams) {
      if (candBigrams.contains(b)) {
        hits++;
      }
    }
    return Math.min(1.0, (double) hits / Math.max(1, Math.min(jobBigrams.size(), 8)));
  }

  private static void addDocFreqs(Map<String, Integer> df, Set<String> terms) {
    for (String t : new HashSet<>(terms)) {
      df.merge(t, 1, Integer::sum);
    }
  }

  private static Map<String, Double> buildTfIdfVector(
      Map<String, Integer> tf, Map<String, Integer> df, int totalDocs) {
    Map<String, Double> vec = new HashMap<>();
    for (Map.Entry<String, Integer> e : tf.entrySet()) {
      int docFreq = df.getOrDefault(e.getKey(), 1);
      double idf = 1.0 + Math.log((double) (totalDocs + 1) / (docFreq + 1));
      double weightedTf = 1.0 + Math.log(e.getValue());
      vec.put(e.getKey(), weightedTf * idf);
    }
    return vec;
  }

  private static double cosine(Map<String, Double> a, Map<String, Double> b) {
    double dot = 0.0;
    double normA = 0.0;
    double normB = 0.0;
    for (Map.Entry<String, Double> e : a.entrySet()) {
      double av = e.getValue();
      normA += av * av;
      Double bv = b.get(e.getKey());
      if (bv != null) {
        dot += av * bv;
      }
    }
    for (double bv : b.values()) {
      normB += bv * bv;
    }
    double denom = Math.sqrt(normA) * Math.sqrt(normB);
    return denom == 0.0 ? 0.0 : dot / denom;
  }

  private record TokenFeatures(
      Map<String, Integer> termCounts, Set<String> canonicalTerms, Set<String> bigrams) {}
}
