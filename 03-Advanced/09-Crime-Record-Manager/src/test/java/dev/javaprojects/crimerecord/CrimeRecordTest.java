package dev.javaprojects.crimerecord;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.GraphicsEnvironment;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Deterministic tests for Argon2id auth, lockout, RBAC, custody timeline, and audit tampering. */
final class CrimeRecordTest {

  private static final class MutableClock extends Clock {
    private Instant now;

    MutableClock(Instant initial) {
      this.now = initial;
    }

    void advance(Duration d) {
      this.now = this.now.plus(d);
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return now;
    }
  }

  @Test
  void lockoutAfterFiveFailuresUnlocksAfterFifteenMinutesAndSessionExpires(@TempDir Path tempDir) {
    MutableClock clock = new MutableClock(Instant.parse("2026-03-01T10:00:00Z"));
    Database db = new Database(tempDir.resolve("auth.db"));
    AuditLogService audit = new AuditLogService(db, clock);
    AuthService auth =
        new AuthService(db, PasswordHasher.forTests(), audit, clock, Duration.ofMinutes(15));

    auth.createUser(null, "agent_one", "Secret#2026".toCharArray(), Role.OFFICER, "Agent One");

    for (int i = 0; i < 4; i++) {
      CrimeRecordException ex =
          assertThrows(
              CrimeRecordException.class,
              () -> auth.login("agent_one", "wrong-pass".toCharArray()));
      assertEquals(CrimeRecordException.ErrorCode.UNAUTHORIZED, ex.code());
    }

    CrimeRecordException locked =
        assertThrows(
            CrimeRecordException.class,
            () -> auth.login("agent_one", "wrong-pass".toCharArray()));
    assertEquals(CrimeRecordException.ErrorCode.LOCKED_OUT, locked.code());

    // Even right password rejected while locked out
    clock.advance(Duration.ofMinutes(10));
    CrimeRecordException stillLocked =
        assertThrows(
            CrimeRecordException.class,
            () -> auth.login("agent_one", "Secret#2026".toCharArray()));
    assertEquals(CrimeRecordException.ErrorCode.LOCKED_OUT, stillLocked.code());

    // After 15 minutes pass, login succeeds cleanly
    clock.advance(Duration.ofMinutes(6));
    AuthService.Session session = auth.login("agent_one", "Secret#2026".toCharArray());
    auth.requireActiveSession(session);

    // Idle timeout expires after 15m inactivity
    clock.advance(Duration.ofMinutes(16));
    CrimeRecordException expired =
        assertThrows(
            CrimeRecordException.class,
            () -> auth.requireActiveSession(session));
    assertEquals(CrimeRecordException.ErrorCode.SESSION_EXPIRED, expired.code());
  }

  @Test
  void rbacMatrixViewerMaskingAdminReopenTimelineAndExports(@TempDir Path tempDir) {
    MutableClock clock = new MutableClock(Instant.parse("2026-03-02T09:00:00Z"));
    Database db = new Database(tempDir.resolve("records.db"));
    AuditLogService audit = new AuditLogService(db, clock);
    AuthService auth =
        new AuthService(db, PasswordHasher.forTests(), audit, clock, Duration.ofMinutes(30));
    CrimeRecordService service = new CrimeRecordService(db, auth, audit, clock);

    long case1 =
        FictionalSeedData.seed(
            auth,
            service,
            "admin-pass".toCharArray(),
            "officer-pass".toCharArray(),
            "viewer-pass".toCharArray());

    AuthService.Session viewer = auth.login("fictional_viewer", "viewer-pass".toCharArray());
    AuthService.Session officer = auth.login("fictional_officer", "officer-pass".toCharArray());
    AuthService.Session admin = auth.login("fictional_admin", "admin-pass".toCharArray());

    // Viewer sees masked PII and cannot mutate
    var viewerPersons = service.listPersonsForCase(viewer, case1);
    assertEquals("****-**-**", viewerPersons.get(0).dob());
    assertEquals("***-REDACTED***", viewerPersons.get(0).contactInfo());
    assertThrows(
        CrimeRecordException.class,
        () -> service.addNote(viewer, case1, "Viewer note attempt"));

    // Officer sees full PII, can add custody/note & close, CANNOT reopen closed case
    var officerPersons = service.listPersonsForCase(officer, case1);
    assertEquals("1991-04-12", officerPersons.get(0).dob());
    clock.advance(Duration.ofMinutes(5));
    service.updateCaseStatus(officer, case1, CrimeRecordService.CaseStatus.CLOSED, "Resolved");
    CrimeRecordException reopenDenied =
        assertThrows(
            CrimeRecordException.class,
            () ->
                service.updateCaseStatus(
                    officer, case1, CrimeRecordService.CaseStatus.OPEN, "Need review"));
    assertEquals(CrimeRecordException.ErrorCode.UNAUTHORIZED, reopenDenied.code());

    // Admin CAN reopen closed case
    clock.advance(Duration.ofMinutes(2));
    service.updateCaseStatus(admin, case1, CrimeRecordService.CaseStatus.OPEN, "Supervisor reopen");

    // Search filters + timeline + HTML/CSV export
    List<CrimeRecordService.CaseRecord> filtered =
        service.searchCases(
            admin, CrimeRecordService.CaseStatus.OPEN, CrimeRecordService.Severity.HIGH,
            "Vance", null, null, "Telemetry");
    assertEquals(1, filtered.size());
    assertTrue(service.getCaseTimeline(admin, case1).size() >= 4);
    assertTrue(service.exportCasesCsv(admin, filtered).contains("CR-FICT-001"));
    assertTrue(service.exportCaseHtml(viewer, case1).contains("***-REDACTED***"));
  }

  @Test
  void auditLogHashChainDetectsSqlRowTampering(@TempDir Path tempDir) throws Exception {
    MutableClock clock = new MutableClock(Instant.parse("2026-03-03T12:00:00Z"));
    Database db = new Database(tempDir.resolve("audit.db"));
    AuditLogService audit = new AuditLogService(db, clock);
    AuthService auth =
        new AuthService(db, PasswordHasher.forTests(), audit, clock, Duration.ofMinutes(15));
    CrimeRecordService service = new CrimeRecordService(db, auth, audit, clock);

    FictionalSeedData.seed(
        auth,
        service,
        "admin-pw".toCharArray(),
        "officer-pw".toCharArray(),
        "viewer-pw".toCharArray());

    assertTrue(audit.verifyChain().valid());
    try (Connection conn = db.openConnection();
        PreparedStatement ps =
            conn.prepareStatement("UPDATE audit_log SET details = 'altered' WHERE seq_id = 2")) {
      ps.executeUpdate();
    }
    AuditLogService.VerificationResult tampered = audit.verifyChain();
    assertFalse(tampered.valid());
    assertEquals(2L, tampered.brokenSeqId());
  }

  @Test
  void swingCrimeRecordFrameSmokeTest(@TempDir Path tempDir) throws Exception {
    Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
    Database db = new Database(tempDir.resolve("ui.db"));
    Clock clock = Clock.systemUTC();
    AuditLogService audit = new AuditLogService(db, clock);
    AuthService auth =
        new AuthService(db, PasswordHasher.forTests(), audit, clock, Duration.ofMinutes(15));
    CrimeRecordService records = new CrimeRecordService(db, auth, audit, clock);

    SwingUtilities.invokeAndWait(
        () -> {
          CrimeRecordFrame frame = new CrimeRecordFrame(auth, records, audit);
          frame.setVisible(true);
          frame.dispose();
        });
  }
}
