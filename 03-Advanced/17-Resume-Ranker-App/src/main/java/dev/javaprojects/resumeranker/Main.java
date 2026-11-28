package dev.javaprojects.resumeranker;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/** CLI entry point for ranking PDF/text resumes with {@code --blind} PII stripping and {@code --demo}. */
public final class Main {
  private Main() {}

  /** Main CLI entrypoint returning non-zero exit code on validation or parsing error. */
  public static void main(String[] args) {
    try {
      run(args);
    } catch (RankerException ex) {
      System.err.println("Error: " + ex.getMessage());
      System.exit(ex.exitCode());
    }
  }

  static void run(String[] args) {
    if (args.length == 0) {
      printUsage();
      throw new RankerException(2, "Missing command. Use rank or --demo.");
    }
    switch (args[0]) {
      case "-h", "--help" -> printUsage();
      case "--demo" -> runDemo();
      case "rank" -> handleRank(args);
      default -> throw new RankerException(2, "Unknown option or command: " + args[0]);
    }
  }

  private static void handleRank(String[] args) {
    Path jobFile = null;
    Path resumesDir = null;
    Path skillsPath = null;
    Path weightsPath = null;
    double minYears = 3.0;
    boolean blind = false;

    for (int i = 1; i < args.length; i++) {
      switch (args[i]) {
        case "--job" -> jobFile = Path.of(requireArg(args, ++i, "--job"));
        case "--resumes" -> resumesDir = Path.of(requireArg(args, ++i, "--resumes"));
        case "--skills" -> skillsPath = Path.of(requireArg(args, ++i, "--skills"));
        case "--weights" -> weightsPath = Path.of(requireArg(args, ++i, "--weights"));
        case "--min-years" -> minYears = Double.parseDouble(requireArg(args, ++i, "--min-years"));
        case "--blind" -> blind = true;
        default -> throw new RankerException(2, "Unknown rank flag: " + args[i]);
      }
    }
    if (jobFile == null || resumesDir == null || !Files.isDirectory(resumesDir)) {
      throw new RankerException(2, "rank requires --job <file> and existing --resumes <dir>");
    }

    SkillTaxonomy tax =
        skillsPath != null ? SkillTaxonomy.load(skillsPath) : SkillTaxonomy.loadBundled();
    ScoringWeights weights =
        weightsPath != null ? ScoringWeights.load(weightsPath) : ScoringWeights.loadBundled();

    String jobText = ResumeParser.readDocumentText(jobFile);
    List<ResumeRanker.ResumeDocument> docs = loadResumesFromDir(resumesDir);
    ResumeRanker ranker =
        new ResumeRanker(tax, weights, new ExperienceExtractor(Clock.systemUTC()));
    List<ResumeRanker.RankedCandidate> ranked =
        ranker.rank(
            new ResumeRanker.JobSpec(jobFile.getFileName().toString(), jobText, minYears),
            docs,
            blind);

    System.out.println(
        "NOTE: Automated score is a triage aid only — final decisions require human review.");
    int pos = 1;
    for (ResumeRanker.RankedCandidate rc : ranked) {
      System.out.printf(
          Locale.ROOT,
          "#%d %-24s Score=%.3f Exp=%.1fy Matched=%s Missing=%s%n",
          pos++,
          rc.id(),
          rc.finalScore(),
          rc.extractedYears(),
          rc.matchedSkills(),
          rc.missingSkills());
    }
  }

  private static void runDemo() {
    Path samplesDir = Path.of("samples");
    Path jobFile = samplesDir.resolve("jobs").resolve("senior-java-backend.txt");
    Path resumesDir = samplesDir.resolve("resumes");
    if (Files.isRegularFile(jobFile) && Files.isDirectory(resumesDir)) {
      handleRank(
          new String[] {
            "rank",
            "--job",
            jobFile.toString(),
            "--resumes",
            resumesDir.toString(),
            "--min-years",
            "4",
            "--blind"
          });
      return;
    }

    // Fallback self-contained in-memory demo when launched outside repo directory
    ResumeRanker ranker =
        new ResumeRanker(
            SkillTaxonomy.loadBundled(),
            ScoringWeights.loadBundled(),
            new ExperienceExtractor(Clock.systemUTC()));
    List<ResumeRanker.RankedCandidate> out =
        ranker.rank(
            new ResumeRanker.JobSpec(
                "Backend",
                "Seeking Java, Spring Boot, PostgreSQL, Kubernetes, and Docker engineer.",
                3.0),
            List.of(
                new ResumeRanker.ResumeDocument(
                    "cand_a.txt",
                    "Name: Jordan Doe\nEmail: j@example.invalid\n2020 - Present\n"
                        + "Built microservices in Java, Spring Boot, k8s, postgres, Docker."),
                new ResumeRanker.ResumeDocument(
                    "cand_b.txt",
                    "Name: Sam Lee\n2024 - Present\nFrontend HTML CSS design.")),
            true);
    System.out.printf(
        Locale.ROOT,
        "TopCandidate=%s Score=%.3f BlindSafe=true%n",
        out.get(0).id(),
        out.get(0).finalScore());
  }

  private static List<ResumeRanker.ResumeDocument> loadResumesFromDir(Path dir) {
    List<ResumeRanker.ResumeDocument> out = new ArrayList<>();
    try (Stream<Path> walk = Files.list(dir)) {
      walk.filter(Files::isRegularFile)
          .filter(
              p -> {
                String n = p.getFileName().toString().toLowerCase(Locale.ROOT);
                return n.endsWith(".txt") || n.endsWith(".pdf") || n.endsWith(".md");
              })
          .sorted()
          .forEach(
              p ->
                  out.add(
                      new ResumeRanker.ResumeDocument(
                          p.getFileName().toString(), ResumeParser.readDocumentText(p))));
      return out;
    } catch (IOException ex) {
      throw new RankerException(1, "Failed reading resumes directory: " + dir, ex);
    }
  }

  private static String requireArg(String[] args, int idx, String flag) {
    if (idx >= args.length) {
      throw new RankerException(2, "Missing value after " + flag);
    }
    return args[idx];
  }

  private static void printUsage() {
    System.out.println(
        """
        Usage: java -jar resume-ranker-app-1.0.0.jar <command>
          --demo     Rank bundled sample resumes with --blind PII stripping
          rank       --job <file> --resumes <dir> [--skills <json>] [--weights <json>] [--min-years <n>] [--blind]
          -h, --help Show usage help
        """);
  }
}
