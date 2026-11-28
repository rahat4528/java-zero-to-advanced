package dev.javaprojects.crimerecord;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

/** Tamper-evident hash-chained audit trail verifying chronological cryptographic linkage. */
public final class AuditLogService {
  private static final String GENESIS_HASH = "GENESIS";

  /** Immutable audit entry stored in SQLite. */
  public record AuditEntry(
      long seqId,
      String timestampUtc,
      String actor,
      String role,
      String action,
      String targetType,
      String targetId,
      String details,
      String prevHash,
      String rowHash) {}

  /** Outcome of walking and hashing the entire {@code audit_log} chain. */
  public record VerificationResult(boolean valid, int totalRows, long brokenSeqId, String message) {}

  private final Database database;
  private final Clock clock;

  /** Creates an audit service over {@code database} timestamped via {@code clock}. */
  public AuditLogService(Database database, Clock clock) {
    this.database = Objects.requireNonNull(database, "database");
    this.clock = Objects.requireNonNull(clock, "clock");
  }

  /** Appends one hash-chained audit row inside the caller's open SQL transaction. */
  public void append(
      Connection conn,
      String actor,
      String role,
      String action,
      String targetType,
      String targetId,
      String details)
      throws SQLException {
    long nextSeq = 1L;
    String prevHash = GENESIS_HASH;
    try (PreparedStatement ps =
            conn.prepareStatement(
                "SELECT seq_id, row_hash FROM audit_log ORDER BY seq_id DESC LIMIT 1");
        ResultSet rs = ps.executeQuery()) {
      if (rs.next()) {
        nextSeq = rs.getLong(1) + 1L;
        prevHash = rs.getString(2);
      }
    }

    String ts = Instant.now(clock).toString();
    String rowHash =
        computeHash(nextSeq, ts, actor, role, action, targetType, targetId, details, prevHash);

    try (PreparedStatement ins =
        conn.prepareStatement(
            "INSERT INTO audit_log(seq_id, timestamp_utc, actor, role, action, "
                + "target_type, target_id, details, prev_hash, row_hash) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
      ins.setLong(1, nextSeq);
      ins.setString(2, ts);
      ins.setString(3, actor);
      ins.setString(4, role);
      ins.setString(5, action);
      ins.setString(6, targetType);
      ins.setString(7, targetId);
      ins.setString(8, details);
      ins.setString(9, prevHash);
      ins.setString(10, rowHash);
      ins.executeUpdate();
    }
  }

  /** Verifies continuity and SHA-256 link integrity across all stored audit rows. */
  public VerificationResult verifyChain() {
    List<AuditEntry> entries = listEntries();
    long expectedSeq = 1L;
    String expectedPrev = GENESIS_HASH;

    for (AuditEntry e : entries) {
      if (e.seqId() != expectedSeq) {
        return new VerificationResult(
            false,
            entries.size(),
            e.seqId(),
            "Audit sequence gap detected at seq_id=" + e.seqId() + " (expected " + expectedSeq + ")");
      }
      if (!MessageDigest.isEqual(
          expectedPrev.getBytes(StandardCharsets.UTF_8),
          e.prevHash().getBytes(StandardCharsets.UTF_8))) {
        return new VerificationResult(
            false,
            entries.size(),
            e.seqId(),
            "Previous hash link mismatch at seq_id=" + e.seqId());
      }
      String recomputed =
          computeHash(
              e.seqId(),
              e.timestampUtc(),
              e.actor(),
              e.role(),
              e.action(),
              e.targetType(),
              e.targetId(),
              e.details(),
              e.prevHash());
      if (!MessageDigest.isEqual(
          recomputed.getBytes(StandardCharsets.UTF_8),
          e.rowHash().getBytes(StandardCharsets.UTF_8))) {
        return new VerificationResult(
            false,
            entries.size(),
            e.seqId(),
            "Row content hash mismatch (tampered record) at seq_id=" + e.seqId());
      }
      expectedSeq++;
      expectedPrev = e.rowHash();
    }
    return new VerificationResult(
        true, entries.size(), -1L, "Audit chain verified cleanly (" + entries.size() + " rows)");
  }

  /** Lists all chronological audit log records for inspection. */
  public List<AuditEntry> listEntries() {
    List<AuditEntry> out = new ArrayList<>();
    try (Connection conn = database.openConnection();
        PreparedStatement ps =
            conn.prepareStatement(
                "SELECT seq_id, timestamp_utc, actor, role, action, target_type, "
                    + "target_id, details, prev_hash, row_hash FROM audit_log ORDER BY seq_id ASC");
        ResultSet rs = ps.executeQuery()) {
      while (rs.next()) {
        out.add(
            new AuditEntry(
                rs.getLong(1),
                rs.getString(2),
                rs.getString(3),
                rs.getString(4),
                rs.getString(5),
                rs.getString(6),
                rs.getString(7),
                rs.getString(8),
                rs.getString(9),
                rs.getString(10)));
      }
      return List.copyOf(out);
    } catch (SQLException ex) {
      throw new CrimeRecordException(
          CrimeRecordException.ErrorCode.STORAGE, "Failed reading audit log", ex);
    }
  }

  private static String computeHash(
      long seqId,
      String ts,
      String actor,
      String role,
      String action,
      String targetType,
      String targetId,
      String details,
      String prevHash) {
    try {
      MessageDigest md = MessageDigest.getInstance("SHA-256");
      String payload =
          String.join(
              "\u001F",
              Long.toString(seqId),
              ts,
              actor,
              role,
              action,
              targetType,
              targetId,
              details,
              prevHash);
      return HexFormat.of().formatHex(md.digest(payload.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException ex) {
      throw new CrimeRecordException(
          CrimeRecordException.ErrorCode.STORAGE, "SHA-256 unavailable", ex);
    }
  }
}
