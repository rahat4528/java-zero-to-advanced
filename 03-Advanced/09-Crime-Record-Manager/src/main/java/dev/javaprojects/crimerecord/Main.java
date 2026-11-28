package dev.javaprojects.crimerecord;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Clock;
import java.time.Duration;
import java.util.Comparator;
import java.util.stream.Stream;
import javax.swing.SwingUtilities;

/** Entry point supporting {@code --demo}, {@code --seed}, {@code --db}, and Swing UI launch. */
public final class Main {
  private Main() {}

  /** CLI and Swing application entry point. */
  public static void main(String[] args) {
    try {
      run(args);
    } catch (CrimeRecordException ex) {
      System.err.println("Error: " + ex.getMessage());
      System.exit(2);
    }
  }

  static void run(String[] args) {
    Path dbPath = Path.of("crime-records-fictional.db");
    boolean demo = false;
    boolean seed = false;

    for (int i = 0; i < args.length; i++) {
      switch (args[i]) {
        case "-h", "--help" -> {
          printUsage();
          return;
        }
        case "--demo" -> demo = true;
        case "--seed" -> seed = true;
        case "--db" -> {
          if (i + 1 >= args.length) {
            throw new CrimeRecordException(
                CrimeRecordException.ErrorCode.VALIDATION, "Missing database path after --db");
          }
          dbPath = Path.of(args[++i]);
        }
        default ->
            throw new CrimeRecordException(
                CrimeRecordException.ErrorCode.VALIDATION, "Unknown option: " + args[i]);
      }
    }

    if (demo) {
      runDemo();
      return;
    }

    Database db = new Database(dbPath);
    Clock clock = Clock.systemUTC();
    AuditLogService audit = new AuditLogService(db, clock);
    AuthService auth =
        new AuthService(db, PasswordHasher.production(), audit, clock, Duration.ofMinutes(15));
    CrimeRecordService records = new CrimeRecordService(db, auth, audit, clock);

    if (seed) {
      char[] adminPw = readEnvPass("CRM_DEMO_ADMIN_PASS", "fictional-admin-pass");
      char[] officerPw = readEnvPass("CRM_DEMO_OFFICER_PASS", "fictional-officer-pass");
      char[] viewerPw = readEnvPass("CRM_DEMO_VIEWER_PASS", "fictional-viewer-pass");
      long caseId = FictionalSeedData.seed(auth, records, adminPw, officerPw, viewerPw);
      System.out.println("Seeded fictional database at " + dbPath + " (sample caseId=" + caseId + ")");
      return;
    }

    SwingUtilities.invokeLater(
        () -> new CrimeRecordFrame(auth, records, audit).setVisible(true));
  }

  private static char[] readEnvPass(String envKey, String fallbackDemoOnly) {
    String val = System.getenv(envKey);
    return (val == null || val.isBlank()) ? fallbackDemoOnly.toCharArray() : val.toCharArray();
  }

  private static void runDemo() {
    System.out.println(
        "NOTE: 09-Crime-Record-Manager uses 100% fictional records for educational demo only.");
    Path tmp = null;
    try {
      tmp = Files.createTempDirectory("crime-record-demo-");
      Path dbFile = tmp.resolve("demo.db");
      Database db = new Database(dbFile);
      Clock clock = Clock.systemUTC();
      AuditLogService audit = new AuditLogService(db, clock);
      AuthService auth =
          new AuthService(db, PasswordHasher.forTests(), audit, clock, Duration.ofMinutes(15));
      CrimeRecordService records = new CrimeRecordService(db, auth, audit, clock);

      char[] adminPw = "demo-admin".toCharArray();
      char[] officerPw = "demo-officer".toCharArray();
      char[] viewerPw = "demo-viewer".toCharArray();
      long case1 = FictionalSeedData.seed(auth, records, adminPw, officerPw, viewerPw);

      AuthService.Session viewer = auth.login("fictional_viewer", viewerPw.clone());
      String maskedDob = records.listPersonsForCase(viewer, case1).get(0).dob();
      auth.logout(viewer);

      AuditLogService.VerificationResult intact = audit.verifyChain();
      try (Connection conn = db.openConnection();
          PreparedStatement tamper =
              conn.prepareStatement("UPDATE audit_log SET details = 'TAMPERED' WHERE seq_id = 1")) {
        tamper.executeUpdate();
      }
      AuditLogService.VerificationResult tampered = audit.verifyChain();

      System.out.println(
          "ViewerMaskedDob="
              + maskedDob
              + " AuditIntact="
              + intact.valid()
              + " TamperDetected="
              + !tampered.valid()
              + " BrokenSeq="
              + tampered.brokenSeqId());
    } catch (Exception ex) {
      throw new CrimeRecordException(CrimeRecordException.ErrorCode.STORAGE, "Demo failed", ex);
    } finally {
      deleteTree(tmp);
    }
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
                  // Best-effort temp cleanup.
                }
              });
    } catch (IOException ignored) {
      // Best-effort cleanup.
    }
  }

  private static void printUsage() {
    System.out.println(
        """
        Usage: java -jar crime-record-manager-1.0.0.jar [options]
          (no args)    Launch Swing Crime Record Manager (Fictional Educational Data)
          --demo       Run Argon2id, RBAC masking, and AuditLog tamper verification demo
          --seed       Populate fictional drill dataset into --db <path>
          --db <path>  SQLite database file path (default: crime-records-fictional.db)
          -h, --help   Show help message
        """);
  }
}
