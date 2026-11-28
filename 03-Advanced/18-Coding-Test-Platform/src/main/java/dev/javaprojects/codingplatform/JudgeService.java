package dev.javaprojects.codingplatform;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

/** Evaluates Java submissions against natural-sorted problem suites and maintains ACM standings. */
public final class JudgeService {

  /** Test input/expected-output pair discovered under a problem directory. */
  public record TestCasePair(String name, String input, String expectedOutput) {}

  /** Persisted submission evaluation report. */
  public record SubmissionReport(
      String username,
      String problemId,
      Verdict verdict,
      int passedTests,
      int totalTests,
      long totalElapsedMs,
      String details) {}

  /** Single participant standing row in ACM penalty scoreboard. */
  public record ScoreboardRow(
      String username, int solvedCount, long totalPenaltyMinutes, int totalSubmissions) {}

  private final Database database;
  private final Sandbox sandbox;
  private final Path problemsRoot;
  private final Clock clock;

  /** Constructs a judge service over {@code problemsRoot} and persistent SQLite DB. */
  public JudgeService(Database database, Sandbox sandbox, Path problemsRoot, Clock clock) {
    this.database = Objects.requireNonNull(database, "database");
    this.sandbox = Objects.requireNonNull(sandbox, "sandbox");
    this.problemsRoot = Objects.requireNonNull(problemsRoot, "problemsRoot");
    this.clock = Objects.requireNonNull(clock, "clock");
    ensureContestStartInitialized();
  }

  /** Discovers sorted {@code test*.in} / {@code test*.out} pairs using natural numeric ordering. */
  public List<TestCasePair> loadTestCases(String problemId) {
    Objects.requireNonNull(problemId, "problemId");
    Path probDir = problemsRoot.resolve(problemId);
    if (!Files.isDirectory(probDir)) {
      throw new PlatformException(2, "Problem directory not found: " + probDir);
    }
    List<Path> inputs;
    try (Stream<Path> walk = Files.list(probDir)) {
      inputs =
          walk.filter(Files::isRegularFile)
              .filter(p -> p.getFileName().toString().endsWith(".in"))
              .sorted(new NaturalOrderComparator())
              .toList();
    } catch (IOException ex) {
      throw new PlatformException(1, "Failed reading problem folder: " + probDir, ex);
    }

    List<TestCasePair> cases = new ArrayList<>(inputs.size());
    for (Path inFile : inputs) {
      String base = inFile.getFileName().toString();
      String outName = base.substring(0, base.length() - 3) + ".out";
      Path outFile = probDir.resolve(outName);
      if (!Files.isRegularFile(outFile)) {
        throw new PlatformException(1, "Missing expected output file: " + outFile);
      }
      try {
        cases.add(
            new TestCasePair(
                base,
                Files.readString(inFile, StandardCharsets.UTF_8),
                Files.readString(outFile, StandardCharsets.UTF_8)));
      } catch (IOException ex) {
        throw new PlatformException(1, "Cannot read test case: " + base, ex);
      }
    }
    return List.copyOf(cases);
  }

  /** Evaluates a Java submission against all tests of {@code problemId} and persists verdict. */
  public SubmissionReport judge(
      String username, String problemId, Path javaSource, Sandbox.Limits limits) {
    Objects.requireNonNull(username, "username");
    Objects.requireNonNull(problemId, "problemId");
    Objects.requireNonNull(javaSource, "javaSource");
    Objects.requireNonNull(limits, "limits");

    List<TestCasePair> tests;
    try {
      tests = loadTestCases(problemId);
    } catch (PlatformException ex) {
      SubmissionReport ie =
          new SubmissionReport(username, problemId, Verdict.IE, 0, 0, 0L, ex.getMessage());
      saveSubmission(ie);
      return ie;
    }

    Path tempDir = null;
    try {
      tempDir = Files.createTempDirectory("ctp-judge-");
      Path stagedSource = tempDir.resolve("Solution.java");
      Files.copy(javaSource, stagedSource);
      Path classesDir = tempDir.resolve("classes");

      Sandbox.CompileOutcome compile = sandbox.compile(stagedSource, classesDir);
      if (!compile.success()) {
        Verdict v = compile.diagnostics().startsWith("IE:") ? Verdict.IE : Verdict.CE;
        SubmissionReport rep =
            new SubmissionReport(username, problemId, v, 0, tests.size(), 0L, compile.diagnostics());
        saveSubmission(rep);
        return rep;
      }

      int passed = 0;
      long elapsedTotal = 0L;
      for (TestCasePair tc : tests) {
        Sandbox.ExecutionOutcome exec =
            sandbox.execute(classesDir, "Solution", tc.input(), limits);
        elapsedTotal += exec.elapsedMs();
        if (exec.verdict() != Verdict.AC) {
          SubmissionReport fail =
              new SubmissionReport(
                  username,
                  problemId,
                  exec.verdict(),
                  passed,
                  tests.size(),
                  elapsedTotal,
                  "Failed on " + tc.name() + ": " + exec.stderr());
          saveSubmission(fail);
          return fail;
        }
        if (!normalizeOutput(exec.stdout()).equals(normalizeOutput(tc.expectedOutput()))) {
          SubmissionReport wa =
              new SubmissionReport(
                  username,
                  problemId,
                  Verdict.WA,
                  passed,
                  tests.size(),
                  elapsedTotal,
                  "Wrong answer on " + tc.name());
          saveSubmission(wa);
          return wa;
        }
        passed++;
      }

      SubmissionReport ac =
          new SubmissionReport(username, problemId, Verdict.AC, passed, tests.size(), elapsedTotal, "Accepted");
      saveSubmission(ac);
      return ac;
    } catch (IOException ex) {
      SubmissionReport ie =
          new SubmissionReport(username, problemId, Verdict.IE, 0, tests.size(), 0L, ex.getMessage());
      saveSubmission(ie);
      return ie;
    } finally {
      deleteTree(tempDir);
    }
  }

  /** Computes ACM ICPC standings: {@code solved DESC, (solveMinutes + 20 * wrongPriorToAc) ASC}. */
  public List<ScoreboardRow> computeScoreboard() {
    Instant contestStart = loadContestStart();
    Map<String, Map<String, ProblemTrack>> tracker = new HashMap<>();
    Map<String, Integer> totalSubs = new HashMap<>();

    try (Connection conn = database.openConnection();
        PreparedStatement ps =
            conn.prepareStatement(
                "SELECT username, problem_id, verdict, submitted_at_utc "
                    + "FROM submissions ORDER BY id ASC");
        ResultSet rs = ps.executeQuery()) {
      while (rs.next()) {
        String user = rs.getString(1);
        String prob = rs.getString(2);
        Verdict verdict = Verdict.valueOf(rs.getString(3));
        Instant submittedAt = Instant.parse(rs.getString(4));

        totalSubs.merge(user, 1, Integer::sum);
        ProblemTrack pt =
            tracker.computeIfAbsent(user, k -> new HashMap<>()).computeIfAbsent(prob, k -> new ProblemTrack());
        if (pt.solved) {
          continue;
        }
        if (verdict == Verdict.AC) {
          pt.solved = true;
          pt.solveMinutes = Math.max(0L, Duration.between(contestStart, submittedAt).toMinutes());
        } else if (verdict.incursPenalty()) {
          pt.wrongAttempts++;
        }
      }
    } catch (SQLException ex) {
      throw new PlatformException(1, "Failed querying scoreboard", ex);
    }

    List<ScoreboardRow> rows = new ArrayList<>();
    for (Map.Entry<String, Map<String, ProblemTrack>> e : tracker.entrySet()) {
      int solved = 0;
      long penalty = 0L;
      for (ProblemTrack pt : e.getValue().values()) {
        if (pt.solved) {
          solved++;
          penalty += pt.solveMinutes + 20L * pt.wrongAttempts;
        }
      }
      rows.add(new ScoreboardRow(e.getKey(), solved, penalty, totalSubs.getOrDefault(e.getKey(), 0)));
    }

    rows.sort(
        Comparator.comparingInt(ScoreboardRow::solvedCount)
            .reversed()
            .thenComparingLong(ScoreboardRow::totalPenaltyMinutes)
            .thenComparing(ScoreboardRow::username));
    return List.copyOf(rows);
  }

  private void ensureContestStartInitialized() {
    try (Connection conn = database.openConnection();
        PreparedStatement ps =
            conn.prepareStatement(
                "INSERT OR IGNORE INTO contest_meta(id, start_utc) VALUES (1, ?)")) {
      ps.setString(1, Instant.now(clock).toString());
      ps.executeUpdate();
    } catch (SQLException ex) {
      throw new PlatformException(1, "Failed saving contest start time", ex);
    }
  }

  private Instant loadContestStart() {
    try (Connection conn = database.openConnection();
        PreparedStatement ps = conn.prepareStatement("SELECT start_utc FROM contest_meta WHERE id = 1");
        ResultSet rs = ps.executeQuery()) {
      return rs.next() ? Instant.parse(rs.getString(1)) : Instant.now(clock);
    } catch (SQLException ex) {
      throw new PlatformException(1, "Failed reading contest start time", ex);
    }
  }

  private void saveSubmission(SubmissionReport r) {
    try (Connection conn = database.openConnection();
        PreparedStatement ps =
            conn.prepareStatement(
                "INSERT INTO submissions(username, problem_id, verdict, passed_tests, "
                    + "total_tests, elapsed_ms, details, submitted_at_utc) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)")) {
      ps.setString(1, r.username());
      ps.setString(2, r.problemId());
      ps.setString(3, r.verdict().name());
      ps.setInt(4, r.passedTests());
      ps.setInt(5, r.totalTests());
      ps.setLong(6, r.totalElapsedMs());
      ps.setString(7, r.details());
      ps.setString(8, Instant.now(clock).toString());
      ps.executeUpdate();
    } catch (SQLException ex) {
      throw new PlatformException(1, "Failed persisting submission", ex);
    }
  }

  static String normalizeOutput(String raw) {
    String[] lines = raw.replace("\r\n", "\n").split("\n", -1);
    List<String> trimmed = new ArrayList<>(lines.length);
    for (String l : lines) {
      int end = l.length();
      while (end > 0 && Character.isWhitespace(l.charAt(end - 1))) {
        end--;
      }
      trimmed.add(l.substring(0, end));
    }
    while (!trimmed.isEmpty() && trimmed.get(trimmed.size() - 1).isEmpty()) {
      trimmed.remove(trimmed.size() - 1);
    }
    return String.join("\n", trimmed);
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

  private static final class ProblemTrack {
    boolean solved;
    long solveMinutes;
    int wrongAttempts;
  }
}
