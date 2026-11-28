package dev.javaprojects.codingplatform;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/** CLI entry point ({@code ctp}) supporting judge submission, ACM scoreboard, and {@code --demo}. */
public final class Main {
  private Main() {}

  /** Main CLI entrypoint mapping usage/sandbox errors to non-zero exit codes. */
  public static void main(String[] args) {
    try {
      run(args);
    } catch (PlatformException ex) {
      System.err.println("Error: " + ex.getMessage());
      System.exit(ex.exitCode());
    }
  }

  static void run(String[] args) {
    if (args.length == 0) {
      printUsage();
      throw new PlatformException(2, "Missing command. Use submit, scoreboard, or --demo.");
    }
    switch (args[0]) {
      case "-h", "--help" -> printUsage();
      case "--demo" -> runDemo();
      case "submit" -> handleSubmit(args);
      case "scoreboard" -> handleScoreboard(args);
      default -> throw new PlatformException(2, "Unknown option or command: " + args[0]);
    }
  }

  private static void handleSubmit(String[] args) {
    String user = "anonymous";
    String problem = null;
    Path source = null;
    Path problemsDir = Path.of("samples", "problems");
    Path dbPath = Path.of("ctp.db");
    boolean useDocker = false;

    for (int i = 1; i < args.length; i++) {
      switch (args[i]) {
        case "--user" -> user = requireArg(args, ++i, "--user");
        case "--problem" -> problem = requireArg(args, ++i, "--problem");
        case "--file" -> source = Path.of(requireArg(args, ++i, "--file"));
        case "--problems-dir" -> problemsDir = Path.of(requireArg(args, ++i, "--problems-dir"));
        case "--db" -> dbPath = Path.of(requireArg(args, ++i, "--db"));
        case "--docker" -> useDocker = true;
        default -> throw new PlatformException(2, "Unknown submit flag: " + args[i]);
      }
    }
    if (problem == null || source == null || !Files.isRegularFile(source)) {
      throw new PlatformException(2, "submit requires --problem <id> and existing --file <Solution.java>");
    }

    Sandbox sandbox =
        useDocker
            ? new Sandbox.DockerSandbox("eclipse-temurin:21-jdk")
            : new Sandbox.LocalProcessSandbox();
    JudgeService judge =
        new JudgeService(new Database(dbPath), sandbox, problemsDir, Clock.systemUTC());
    JudgeService.SubmissionReport rep =
        judge.judge(
            user,
            problem,
            source,
            new Sandbox.Limits(Duration.ofSeconds(2), 64, 64 * 1024));
    System.out.printf(
        "Verdict=%s Passed=%d/%d ElapsedMs=%d Details=%s%n",
        rep.verdict(), rep.passedTests(), rep.totalTests(), rep.totalElapsedMs(), rep.details());
  }

  private static void handleScoreboard(String[] args) {
    Path dbPath = Path.of("ctp.db");
    Path problemsDir = Path.of("samples", "problems");
    for (int i = 1; i < args.length; i++) {
      switch (args[i]) {
        case "--db" -> dbPath = Path.of(requireArg(args, ++i, "--db"));
        case "--problems-dir" -> problemsDir = Path.of(requireArg(args, ++i, "--problems-dir"));
        default -> throw new PlatformException(2, "Unknown scoreboard flag: " + args[i]);
      }
    }
    JudgeService judge =
        new JudgeService(
            new Database(dbPath), new Sandbox.LocalProcessSandbox(), problemsDir, Clock.systemUTC());
    List<JudgeService.ScoreboardRow> rows = judge.computeScoreboard();
    int rank = 1;
    for (JudgeService.ScoreboardRow r : rows) {
      System.out.printf(
          "#%d %-16s Solved=%d Penalty=%d Submissions=%d%n",
          rank++, r.username(), r.solvedCount(), r.totalPenaltyMinutes(), r.totalSubmissions());
    }
  }

  private static void runDemo() {
    System.out.println(
        "SECURITY NOTE: LocalProcessSandbox has NO OS container/SecurityManager isolation; use --docker for untrusted code.");
    Path problemsDir = Path.of("samples", "problems");
    Path solsDir = Path.of("samples", "solutions");
    if (!Files.isDirectory(problemsDir) || !Files.isDirectory(solsDir)) {
      throw new PlatformException(
          1, "Run from project root containing samples/problems and samples/solutions.");
    }

    Path tmp = null;
    try {
      tmp = Files.createTempDirectory("ctp-demo-");
      JudgeService judge =
          new JudgeService(
              new Database(tmp.resolve("demo.db")),
              new Sandbox.LocalProcessSandbox(),
              problemsDir,
              Clock.systemUTC());
      Sandbox.Limits fastLimits = new Sandbox.Limits(Duration.ofMillis(450), 16, 4096);

      var ac = judge.judge("alice", "p1_sum_two", solsDir.resolve("SumAc.java"), fastLimits);
      var wa = judge.judge("bob", "p1_sum_two", solsDir.resolve("SumWa.java"), fastLimits);
      var tle = judge.judge("bob", "p1_sum_two", solsDir.resolve("SumTle.java"), fastLimits);
      var mle = judge.judge("bob", "p1_sum_two", solsDir.resolve("SumMle.java"), fastLimits);
      var re = judge.judge("bob", "p1_sum_two", solsDir.resolve("SumRe.java"), fastLimits);
      var ce = judge.judge("bob", "p1_sum_two", solsDir.resolve("SumCe.java"), fastLimits);
      var ole = judge.judge("bob", "p1_sum_two", solsDir.resolve("SumOle.java"), fastLimits);
      var ie = judge.judge("bob", "nonexistent_problem", solsDir.resolve("SumAc.java"), fastLimits);

      System.out.printf(
          "Matrix=[%s %s %s %s %s %s %s %s] P1Tests=%d%n",
          ac.verdict(),
          wa.verdict(),
          tle.verdict(),
          mle.verdict(),
          re.verdict(),
          ce.verdict(),
          ole.verdict(),
          ie.verdict(),
          ac.passedTests());
    } catch (IOException ex) {
      throw new PlatformException(1, "Demo failed", ex);
    } finally {
      deleteTree(tmp);
    }
  }

  private static String requireArg(String[] args, int idx, String flag) {
    if (idx >= args.length) {
      throw new PlatformException(2, "Missing value after " + flag);
    }
    return args[idx];
  }

  private static void deleteTree(Path root) {
    if (root == null || !Files.exists(root)) {
      return;
    }
    try (Stream<Path> walk = Files.walk(root)) {
      walk.sorted(Comparator.reverseOrder())
          .forEach(
              p -> {
                try {
                  Files.deleteIfExists(p);
                } catch (IOException ignored) {
                  // Best-effort cleanup.
                }
              });
    } catch (IOException ignored) {
      // Best-effort cleanup.
    }
  }

  private static void printUsage() {
    System.out.println(
        """
        Usage: java -jar coding-test-platform-1.0.0.jar <command>
          --demo        Run 8-verdict matrix (AC/WA/TLE/MLE/RE/CE/OLE/IE) against sample problems
          submit        --user <u> --problem <id> --file <Solution.java> [--docker]
          scoreboard    --db <ctp.db>
          -h, --help    Show usage help
        """);
  }
}
