package dev.javaprojects.crimerecord;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/** Case, person, evidence chain-of-custody, note, timeline, and export service enforcing RBAC. */
public final class CrimeRecordService {

  /** Lifecycle status of an investigation case. */
  public enum CaseStatus {
    OPEN,
    UNDER_INVESTIGATION,
    CLOSED
  }

  /** Severity tier assigned to an investigation case. */
  public enum Severity {
    LOW,
    MEDIUM,
    HIGH,
    CRITICAL
  }

  /** Immutable case view returned to callers. */
  public record CaseRecord(
      long id,
      String caseNumber,
      String title,
      String category,
      Severity severity,
      CaseStatus status,
      String summary,
      String leadOfficer,
      String openedAtUtc,
      String updatedAtUtc,
      String closedAtUtc) {}

  /** Associated person entry (PII fields masked automatically for VIEWER role). */
  public record PersonRecord(
      long id,
      long caseId,
      String fullName,
      String roleInCase,
      String dob,
      String contactInfo,
      String address) {}

  /** Tracked physical or digital evidence item. */
  public record EvidenceRecord(
      long id,
      long caseId,
      String tagNumber,
      String description,
      String collectedBy,
      String collectedAtUtc) {}

  /** Custody handoff record linked to an evidence item. */
  public record CustodyTransferRecord(
      long id,
      long evidenceId,
      String fromCustodian,
      String toCustodian,
      String reason,
      String transferredAtUtc) {}

  /** Chronological timeline event synthesized across case lifecycle, custody, and notes. */
  public record TimelineEvent(String timestampUtc, String category, String actor, String details) {}

  private static final String SEARCH_CASES_SQL =
      """
      SELECT id, case_number, title, category, severity, status, summary, lead_officer,
             opened_at_utc, updated_at_utc, closed_at_utc
        FROM cases
       WHERE (? IS NULL OR status = ?)
         AND (? IS NULL OR severity = ?)
         AND (? IS NULL OR LOWER(lead_officer) LIKE ?)
         AND (? IS NULL OR opened_at_utc >= ?)
         AND (? IS NULL OR opened_at_utc <= ?)
         AND (? IS NULL OR LOWER(title || ' ' || summary || ' ' || case_number) LIKE ?)
       ORDER BY opened_at_utc DESC, id DESC
      """;

  private final Database database;
  private final AuthService authService;
  private final AuditLogService auditLog;
  private final Clock clock;

  /** Constructs the case record service wired with database, auth, audit log, and clock. */
  public CrimeRecordService(
      Database database, AuthService authService, AuditLogService auditLog, Clock clock) {
    this.database = Objects.requireNonNull(database, "database");
    this.authService = Objects.requireNonNull(authService, "authService");
    this.auditLog = Objects.requireNonNull(auditLog, "auditLog");
    this.clock = Objects.requireNonNull(clock, "clock");
  }

  /** Creates a new open investigation case and logs an audit entry atomically. */
  public long createCase(
      AuthService.Session session,
      String caseNumber,
      String title,
      String category,
      Severity severity,
      String summary,
      String leadOfficer) {
    requireMutationRole(session);
    requireNonBlank(caseNumber, "caseNumber");
    requireNonBlank(title, "title");
    requireNonBlank(category, "category");
    requireNonBlank(leadOfficer, "leadOfficer");
    Objects.requireNonNull(severity, "severity");
    String now = Instant.now(clock).toString();

    try (Connection conn = database.openConnection()) {
      conn.setAutoCommit(false);
      try {
        long id;
        try (PreparedStatement ins =
            conn.prepareStatement(
                "INSERT INTO cases(case_number, title, category, severity, status, summary, "
                    + "lead_officer, opened_at_utc, updated_at_utc) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                Statement.RETURN_GENERATED_KEYS)) {
          ins.setString(1, caseNumber.trim());
          ins.setString(2, title.trim());
          ins.setString(3, category.trim());
          ins.setString(4, severity.name());
          ins.setString(5, CaseStatus.OPEN.name());
          ins.setString(6, summary == null ? "" : summary.trim());
          ins.setString(7, leadOfficer.trim());
          ins.setString(8, now);
          ins.setString(9, now);
          ins.executeUpdate();
          try (ResultSet keys = ins.getGeneratedKeys()) {
            keys.next();
            id = keys.getLong(1);
          }
        }
        auditLog.append(
            conn,
            session.username(),
            session.role().name(),
            "CASE_CREATE",
            "CASE",
            caseNumber.trim(),
            "title=" + title.trim());
        conn.commit();
        return id;
      } catch (SQLException ex) {
        conn.rollback();
        throw ex;
      } finally {
        conn.setAutoCommit(true);
      }
    } catch (SQLException ex) {
      throw new CrimeRecordException(
          CrimeRecordException.ErrorCode.STORAGE, "Failed creating case " + caseNumber, ex);
    }
  }

  /** Updates a non-closed case status; transitioning FROM {@code CLOSED} requires ADMIN. */
  public void updateCaseStatus(
      AuthService.Session session, long caseId, CaseStatus nextStatus, String reason) {
    authService.requireActiveSession(session);
    Objects.requireNonNull(nextStatus, "nextStatus");
    if (!session.role().canMutateRecords()) {
      throw new CrimeRecordException(
          CrimeRecordException.ErrorCode.UNAUTHORIZED, "VIEWER cannot modify case status.");
    }

    String now = Instant.now(clock).toString();
    try (Connection conn = database.openConnection()) {
      conn.setAutoCommit(false);
      try {
        CaseStatus currentStatus;
        String caseNumber;
        try (PreparedStatement sel =
            conn.prepareStatement("SELECT status, case_number FROM cases WHERE id = ?")) {
          sel.setLong(1, caseId);
          try (ResultSet rs = sel.executeQuery()) {
            if (!rs.next()) {
              throw new CrimeRecordException(
                  CrimeRecordException.ErrorCode.NOT_FOUND, "Case not found: " + caseId);
            }
            currentStatus = CaseStatus.valueOf(rs.getString(1));
            caseNumber = rs.getString(2);
          }
        }

        if (currentStatus == CaseStatus.CLOSED && nextStatus != CaseStatus.CLOSED) {
          if (!session.role().isAdmin()) {
            auditLog.append(
                conn,
                session.username(),
                session.role().name(),
                "CASE_REOPEN_DENIED",
                "CASE",
                caseNumber,
                "Non-ADMIN attempted reopen");
            conn.commit();
            throw new CrimeRecordException(
                CrimeRecordException.ErrorCode.UNAUTHORIZED,
                "Only ADMIN may reopen a CLOSED case.");
          }
        }

        String closedAt = nextStatus == CaseStatus.CLOSED ? now : null;
        try (PreparedStatement upd =
            conn.prepareStatement(
                "UPDATE cases SET status = ?, updated_at_utc = ?, closed_at_utc = ? WHERE id = ?")) {
          upd.setString(1, nextStatus.name());
          upd.setString(2, now);
          upd.setString(3, closedAt);
          upd.setLong(4, caseId);
          upd.executeUpdate();
        }
        String action =
            currentStatus == CaseStatus.CLOSED && nextStatus != CaseStatus.CLOSED
                ? "CASE_REOPEN"
                : "CASE_STATUS";
        auditLog.append(
            conn,
            session.username(),
            session.role().name(),
            action,
            "CASE",
            caseNumber,
            currentStatus + "->" + nextStatus + " reason=" + (reason == null ? "" : reason));
        conn.commit();
      } catch (SQLException ex) {
        conn.rollback();
        throw ex;
      } finally {
        conn.setAutoCommit(true);
      }
    } catch (SQLException ex) {
      throw new CrimeRecordException(
          CrimeRecordException.ErrorCode.STORAGE, "Failed updating case status", ex);
    }
  }

  /** Associates a fictional witness/suspect/reporter person with a case. */
  public long addPerson(
      AuthService.Session session,
      long caseId,
      String fullName,
      String roleInCase,
      String dob,
      String contactInfo,
      String address) {
    requireMutationRole(session);
    requireNonBlank(fullName, "fullName");
    requireNonBlank(roleInCase, "roleInCase");

    try (Connection conn = database.openConnection()) {
      conn.setAutoCommit(false);
      try {
        ensureCaseExists(conn, caseId);
        long id;
        try (PreparedStatement ins =
            conn.prepareStatement(
                "INSERT INTO persons(case_id, full_name, role_in_case, dob, contact_info, "
                    + "address) VALUES (?, ?, ?, ?, ?, ?)",
                Statement.RETURN_GENERATED_KEYS)) {
          ins.setLong(1, caseId);
          ins.setString(2, fullName.trim());
          ins.setString(3, roleInCase.trim());
          ins.setString(4, dob == null ? "" : dob.trim());
          ins.setString(5, contactInfo == null ? "" : contactInfo.trim());
          ins.setString(6, address == null ? "" : address.trim());
          ins.executeUpdate();
          try (ResultSet keys = ins.getGeneratedKeys()) {
            keys.next();
            id = keys.getLong(1);
          }
        }
        auditLog.append(
            conn,
            session.username(),
            session.role().name(),
            "PERSON_ADD",
            "CASE",
            Long.toString(caseId),
            "name=" + fullName.trim() + ", role=" + roleInCase.trim());
        conn.commit();
        return id;
      } catch (SQLException ex) {
        conn.rollback();
        throw ex;
      } finally {
        conn.setAutoCommit(true);
      }
    } catch (SQLException ex) {
      throw new CrimeRecordException(
          CrimeRecordException.ErrorCode.STORAGE, "Failed adding person", ex);
    }
  }

  /** Lists persons attached to a case while masking sensitive PII fields for VIEWER sessions. */
  public List<PersonRecord> listPersonsForCase(AuthService.Session session, long caseId) {
    authService.requireActiveSession(session);
    boolean canViewPii = session.role().canViewSensitivePii();
    List<PersonRecord> out = new ArrayList<>();
    try (Connection conn = database.openConnection();
        PreparedStatement ps =
            conn.prepareStatement(
                "SELECT id, case_id, full_name, role_in_case, dob, contact_info, address "
                    + "FROM persons WHERE case_id = ? ORDER BY id ASC")) {
      ps.setLong(1, caseId);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          String dob = canViewPii ? rs.getString(5) : "****-**-**";
          String contact = canViewPii ? rs.getString(6) : "***-REDACTED***";
          String address = canViewPii ? rs.getString(7) : "***-REDACTED***";
          out.add(
              new PersonRecord(
                  rs.getLong(1),
                  rs.getLong(2),
                  rs.getString(3),
                  rs.getString(4),
                  dob,
                  contact,
                  address));
        }
      }
      return List.copyOf(out);
    } catch (SQLException ex) {
      throw new CrimeRecordException(
          CrimeRecordException.ErrorCode.STORAGE, "Failed listing persons", ex);
    }
  }

  /** Logs an evidence item and initializes custody under the collecting custodian. */
  public long addEvidence(
      AuthService.Session session,
      long caseId,
      String tagNumber,
      String description,
      String collectedBy) {
    requireMutationRole(session);
    requireNonBlank(tagNumber, "tagNumber");
    requireNonBlank(description, "description");
    requireNonBlank(collectedBy, "collectedBy");
    String now = Instant.now(clock).toString();

    try (Connection conn = database.openConnection()) {
      conn.setAutoCommit(false);
      try {
        ensureCaseExists(conn, caseId);
        long id;
        try (PreparedStatement ins =
            conn.prepareStatement(
                "INSERT INTO evidence_items(case_id, tag_number, description, collected_by, "
                    + "collected_at_utc) VALUES (?, ?, ?, ?, ?)",
                Statement.RETURN_GENERATED_KEYS)) {
          ins.setLong(1, caseId);
          ins.setString(2, tagNumber.trim());
          ins.setString(3, description.trim());
          ins.setString(4, collectedBy.trim());
          ins.setString(5, now);
          ins.executeUpdate();
          try (ResultSet keys = ins.getGeneratedKeys()) {
            keys.next();
            id = keys.getLong(1);
          }
        }
        try (PreparedStatement tx =
            conn.prepareStatement(
                "INSERT INTO custody_transfers(evidence_id, from_custodian, to_custodian, reason, "
                    + "transferred_at_utc) VALUES (?, ?, ?, ?, ?)")) {
          tx.setLong(1, id);
          tx.setString(2, "SCENE_COLLECTION");
          tx.setString(3, collectedBy.trim());
          tx.setString(4, "Initial evidence intake");
          tx.setString(5, now);
          tx.executeUpdate();
        }
        auditLog.append(
            conn,
            session.username(),
            session.role().name(),
            "EVIDENCE_ADD",
            "EVIDENCE",
            tagNumber.trim(),
            "caseId=" + caseId);
        conn.commit();
        return id;
      } catch (SQLException ex) {
        conn.rollback();
        throw ex;
      } finally {
        conn.setAutoCommit(true);
      }
    } catch (SQLException ex) {
      throw new CrimeRecordException(
          CrimeRecordException.ErrorCode.STORAGE, "Failed adding evidence item", ex);
    }
  }

  /** Appends an immutable chain-of-custody transfer step to an evidence item. */
  public void transferCustody(
      AuthService.Session session,
      long evidenceId,
      String toCustodian,
      String reason) {
    requireMutationRole(session);
    requireNonBlank(toCustodian, "toCustodian");
    requireNonBlank(reason, "reason");
    String now = Instant.now(clock).toString();

    try (Connection conn = database.openConnection()) {
      conn.setAutoCommit(false);
      try {
        String tag;
        try (PreparedStatement sel =
            conn.prepareStatement("SELECT tag_number FROM evidence_items WHERE id = ?")) {
          sel.setLong(1, evidenceId);
          try (ResultSet rs = sel.executeQuery()) {
            if (!rs.next()) {
              throw new CrimeRecordException(
                  CrimeRecordException.ErrorCode.NOT_FOUND, "Evidence not found: " + evidenceId);
            }
            tag = rs.getString(1);
          }
        }

        String currentCustodian = "UNKNOWN";
        try (PreparedStatement last =
            conn.prepareStatement(
                "SELECT to_custodian FROM custody_transfers WHERE evidence_id = ? "
                    + "ORDER BY id DESC LIMIT 1")) {
          last.setLong(1, evidenceId);
          try (ResultSet rs = last.executeQuery()) {
            if (rs.next()) {
              currentCustodian = rs.getString(1);
            }
          }
        }

        try (PreparedStatement ins =
            conn.prepareStatement(
                "INSERT INTO custody_transfers(evidence_id, from_custodian, to_custodian, reason, "
                    + "transferred_at_utc) VALUES (?, ?, ?, ?, ?)")) {
          ins.setLong(1, evidenceId);
          ins.setString(2, currentCustodian);
          ins.setString(3, toCustodian.trim());
          ins.setString(4, reason.trim());
          ins.setString(5, now);
          ins.executeUpdate();
        }
        auditLog.append(
            conn,
            session.username(),
            session.role().name(),
            "CUSTODY_TRANSFER",
            "EVIDENCE",
            tag,
            currentCustodian + "->" + toCustodian.trim());
        conn.commit();
      } catch (SQLException ex) {
        conn.rollback();
        throw ex;
      } finally {
        conn.setAutoCommit(true);
      }
    } catch (SQLException ex) {
      throw new CrimeRecordException(
          CrimeRecordException.ErrorCode.STORAGE, "Failed transferring custody", ex);
    }
  }

  /** Appends an investigative note to an existing case. */
  public void addNote(AuthService.Session session, long caseId, String content) {
    requireMutationRole(session);
    requireNonBlank(content, "content");
    String now = Instant.now(clock).toString();

    try (Connection conn = database.openConnection()) {
      conn.setAutoCommit(false);
      try {
        ensureCaseExists(conn, caseId);
        try (PreparedStatement ins =
            conn.prepareStatement(
                "INSERT INTO case_notes(case_id, author, content, created_at_utc) "
                    + "VALUES (?, ?, ?, ?)")) {
          ins.setLong(1, caseId);
          ins.setString(2, session.username());
          ins.setString(3, content.trim());
          ins.setString(4, now);
          ins.executeUpdate();
        }
        auditLog.append(
            conn,
            session.username(),
            session.role().name(),
            "NOTE_ADD",
            "CASE",
            Long.toString(caseId),
            "len=" + content.trim().length());
        conn.commit();
      } catch (SQLException ex) {
        conn.rollback();
        throw ex;
      } finally {
        conn.setAutoCommit(true);
      }
    } catch (SQLException ex) {
      throw new CrimeRecordException(
          CrimeRecordException.ErrorCode.STORAGE, "Failed adding note", ex);
    }
  }

  /** Searches cases with optional status, severity, officer, date-range, and text filters. */
  public List<CaseRecord> searchCases(
      AuthService.Session session,
      CaseStatus status,
      Severity severity,
      String officerFilter,
      String fromUtc,
      String toUtc,
      String textQuery) {
    authService.requireActiveSession(session);
    String stStr = status == null ? null : status.name();
    String sevStr = severity == null ? null : severity.name();
    String offPattern =
        officerFilter == null || officerFilter.isBlank()
            ? null
            : "%" + officerFilter.trim().toLowerCase(Locale.ROOT) + "%";
    String fromStr = fromUtc == null || fromUtc.isBlank() ? null : fromUtc.trim();
    String toStr = toUtc == null || toUtc.isBlank() ? null : toUtc.trim();
    String txtPattern =
        textQuery == null || textQuery.isBlank()
            ? null
            : "%" + textQuery.trim().toLowerCase(Locale.ROOT) + "%";

    List<CaseRecord> results = new ArrayList<>();
    try (Connection conn = database.openConnection();
        PreparedStatement ps = conn.prepareStatement(SEARCH_CASES_SQL)) {
      ps.setString(1, stStr);
      ps.setString(2, stStr);
      ps.setString(3, sevStr);
      ps.setString(4, sevStr);
      ps.setString(5, offPattern);
      ps.setString(6, offPattern);
      ps.setString(7, fromStr);
      ps.setString(8, fromStr);
      ps.setString(9, toStr);
      ps.setString(10, toStr);
      ps.setString(11, txtPattern);
      ps.setString(12, txtPattern);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          results.add(readCaseRow(rs));
        }
      }
      return List.copyOf(results);
    } catch (SQLException ex) {
      throw new CrimeRecordException(
          CrimeRecordException.ErrorCode.STORAGE, "Failed querying cases", ex);
    }
  }

  /** Lists evidence records linked to a case. */
  public List<EvidenceRecord> listEvidenceForCase(AuthService.Session session, long caseId) {
    authService.requireActiveSession(session);
    List<EvidenceRecord> out = new ArrayList<>();
    try (Connection conn = database.openConnection();
        PreparedStatement ps =
            conn.prepareStatement(
                "SELECT id, case_id, tag_number, description, collected_by, collected_at_utc "
                    + "FROM evidence_items WHERE case_id = ? ORDER BY id ASC")) {
      ps.setLong(1, caseId);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          out.add(
              new EvidenceRecord(
                  rs.getLong(1),
                  rs.getLong(2),
                  rs.getString(3),
                  rs.getString(4),
                  rs.getString(5),
                  rs.getString(6)));
        }
      }
      return List.copyOf(out);
    } catch (SQLException ex) {
      throw new CrimeRecordException(
          CrimeRecordException.ErrorCode.STORAGE, "Failed listing evidence", ex);
    }
  }

  /** Lists chronological chain-of-custody entries for an evidence item. */
  public List<CustodyTransferRecord> listCustodyHistory(
      AuthService.Session session, long evidenceId) {
    authService.requireActiveSession(session);
    List<CustodyTransferRecord> out = new ArrayList<>();
    try (Connection conn = database.openConnection();
        PreparedStatement ps =
            conn.prepareStatement(
                "SELECT id, evidence_id, from_custodian, to_custodian, reason, transferred_at_utc "
                    + "FROM custody_transfers WHERE evidence_id = ? ORDER BY id ASC")) {
      ps.setLong(1, evidenceId);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          out.add(
              new CustodyTransferRecord(
                  rs.getLong(1),
                  rs.getLong(2),
                  rs.getString(3),
                  rs.getString(4),
                  rs.getString(5),
                  rs.getString(6)));
        }
      }
      return List.copyOf(out);
    } catch (SQLException ex) {
      throw new CrimeRecordException(
          CrimeRecordException.ErrorCode.STORAGE, "Failed listing custody chain", ex);
    }
  }

  /** Builds a sorted chronological timeline across opening/closing, evidence custody, and notes. */
  public List<TimelineEvent> getCaseTimeline(AuthService.Session session, long caseId) {
    authService.requireActiveSession(session);
    List<TimelineEvent> events = new ArrayList<>();
    try (Connection conn = database.openConnection()) {
      CaseRecord c = loadCaseById(conn, caseId);
      events.add(
          new TimelineEvent(
              c.openedAtUtc(), "CASE_OPENED", c.leadOfficer(), c.caseNumber() + " — " + c.title()));
      if (c.closedAtUtc() != null) {
        events.add(
            new TimelineEvent(c.closedAtUtc(), "CASE_CLOSED", c.leadOfficer(), "Case closed"));
      }

      try (PreparedStatement evPs =
          conn.prepareStatement(
              "SELECT e.tag_number, ct.from_custodian, ct.to_custodian, ct.reason, "
                  + "ct.transferred_at_utc FROM custody_transfers ct "
                  + "JOIN evidence_items e ON e.id = ct.evidence_id "
                  + "WHERE e.case_id = ?")) {
        evPs.setLong(1, caseId);
        try (ResultSet rs = evPs.executeQuery()) {
          while (rs.next()) {
            events.add(
                new TimelineEvent(
                    rs.getString(5),
                    "CUSTODY",
                    rs.getString(3),
                    rs.getString(1)
                        + ": "
                        + rs.getString(2)
                        + " -> "
                        + rs.getString(3)
                        + " ("
                        + rs.getString(4)
                        + ")"));
          }
        }
      }

      try (PreparedStatement notePs =
          conn.prepareStatement(
              "SELECT author, content, created_at_utc FROM case_notes WHERE case_id = ?")) {
        notePs.setLong(1, caseId);
        try (ResultSet rs = notePs.executeQuery()) {
          while (rs.next()) {
            events.add(
                new TimelineEvent(rs.getString(3), "NOTE", rs.getString(1), rs.getString(2)));
          }
        }
      }

      events.sort(Comparator.comparing(TimelineEvent::timestampUtc));
      return List.copyOf(events);
    } catch (SQLException ex) {
      throw new CrimeRecordException(
          CrimeRecordException.ErrorCode.STORAGE, "Failed building case timeline", ex);
    }
  }

  /** Exports case rows as formula-safe CSV text. */
  public String exportCasesCsv(AuthService.Session session, List<CaseRecord> cases) {
    authService.requireActiveSession(session);
    Objects.requireNonNull(cases, "cases");
    StringBuilder sb = new StringBuilder();
    sb.append("case_number,title,category,severity,status,lead_officer,opened_at_utc\n");
    for (CaseRecord c : cases) {
      sb.append(csvCell(c.caseNumber())).append(',');
      sb.append(csvCell(c.title())).append(',');
      sb.append(csvCell(c.category())).append(',');
      sb.append(csvCell(c.severity().name())).append(',');
      sb.append(csvCell(c.status().name())).append(',');
      sb.append(csvCell(c.leadOfficer())).append(',');
      sb.append(csvCell(c.openedAtUtc())).append('\n');
    }
    return sb.toString();
  }

  /** Exports an HTML summary report honoring Viewer PII redaction and HTML escaping. */
  public String exportCaseHtml(AuthService.Session session, long caseId) {
    authService.requireActiveSession(session);
    CaseRecord c;
    try (Connection conn = database.openConnection()) {
      c = loadCaseById(conn, caseId);
    } catch (SQLException ex) {
      throw new CrimeRecordException(
          CrimeRecordException.ErrorCode.STORAGE, "Failed loading case for HTML export", ex);
    }
    List<PersonRecord> persons = listPersonsForCase(session, caseId);
    List<TimelineEvent> timeline = getCaseTimeline(session, caseId);

    StringBuilder html = new StringBuilder();
    html.append("<!DOCTYPE html><html lang=\"en\"><head><meta charset=\"UTF-8\">");
    html.append("<title>").append(escapeHtml(c.caseNumber())).append("</title></head><body>");
    html.append("<p><em>Fictional educational record summary — not real data.</em></p>");
    html.append("<h1>").append(escapeHtml(c.caseNumber())).append(": ")
        .append(escapeHtml(c.title())).append("</h1>");
    html.append("<p>Status: ").append(c.status()).append(" | Severity: ")
        .append(c.severity()).append(" | Lead: ").append(escapeHtml(c.leadOfficer())).append("</p>");
    html.append("<p>").append(escapeHtml(c.summary())).append("</p>");
    html.append("<h2>Associated Persons</h2><ul>");
    for (PersonRecord p : persons) {
      html.append("<li>").append(escapeHtml(p.fullName())).append(" (")
          .append(escapeHtml(p.roleInCase())).append(") — DOB: ").append(escapeHtml(p.dob()))
          .append(", Contact: ").append(escapeHtml(p.contactInfo())).append("</li>");
    }
    html.append("</ul><h2>Timeline</h2><ul>");
    for (TimelineEvent ev : timeline) {
      html.append("<li>[").append(escapeHtml(ev.timestampUtc())).append("] ")
          .append(escapeHtml(ev.category())).append(": ").append(escapeHtml(ev.details()))
          .append("</li>");
    }
    html.append("</ul></body></html>");
    return html.toString();
  }

  private void requireMutationRole(AuthService.Session session) {
    authService.requireActiveSession(session);
    if (!session.role().canMutateRecords()) {
      throw new CrimeRecordException(
          CrimeRecordException.ErrorCode.UNAUTHORIZED,
          "Role " + session.role() + " has read-only access.");
    }
  }

  private static void ensureCaseExists(Connection conn, long caseId) throws SQLException {
    try (PreparedStatement sel = conn.prepareStatement("SELECT 1 FROM cases WHERE id = ?")) {
      sel.setLong(1, caseId);
      try (ResultSet rs = sel.executeQuery()) {
        if (!rs.next()) {
          throw new CrimeRecordException(
              CrimeRecordException.ErrorCode.NOT_FOUND, "Case not found: " + caseId);
        }
      }
    }
  }

  private static CaseRecord loadCaseById(Connection conn, long caseId) throws SQLException {
    try (PreparedStatement sel =
        conn.prepareStatement(
            "SELECT id, case_number, title, category, severity, status, summary, lead_officer, "
                + "opened_at_utc, updated_at_utc, closed_at_utc FROM cases WHERE id = ?")) {
      sel.setLong(1, caseId);
      try (ResultSet rs = sel.executeQuery()) {
        if (!rs.next()) {
          throw new CrimeRecordException(
              CrimeRecordException.ErrorCode.NOT_FOUND, "Case not found: " + caseId);
        }
        return readCaseRow(rs);
      }
    }
  }

  private static CaseRecord readCaseRow(ResultSet rs) throws SQLException {
    return new CaseRecord(
        rs.getLong(1),
        rs.getString(2),
        rs.getString(3),
        rs.getString(4),
        Severity.valueOf(rs.getString(5)),
        CaseStatus.valueOf(rs.getString(6)),
        rs.getString(7),
        rs.getString(8),
        rs.getString(9),
        rs.getString(10),
        rs.getString(11));
  }

  private static void requireNonBlank(String value, String fieldName) {
    if (value == null || value.isBlank()) {
      throw new CrimeRecordException(
          CrimeRecordException.ErrorCode.VALIDATION, fieldName + " cannot be blank.");
    }
  }

  private static String csvCell(String raw) {
    String safe = raw == null ? "" : raw;
    if (!safe.isEmpty()
        && (safe.charAt(0) == '='
            || safe.charAt(0) == '+'
            || safe.charAt(0) == '-'
            || safe.charAt(0) == '@')) {
      safe = "'" + safe;
    }
    return "\"" + safe.replace("\"", "\"\"") + "\"";
  }

  private static String escapeHtml(String raw) {
    if (raw == null) {
      return "";
    }
    return raw.replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&#39;");
  }
}
