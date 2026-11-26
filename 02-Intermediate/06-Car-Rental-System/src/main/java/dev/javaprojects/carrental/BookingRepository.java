package dev.javaprojects.carrental;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Persistence repository managing reservations inside SQLite. */
public final class BookingRepository {
  private static final String SELECT_COLS =
      """
      SELECT id, vehicle_id, customer_id, start_date, end_date, status,
             base_quote_cents, deposit_cents, late_fee_cents, damage_fee_cents,
             cancellation_fee_cents, total_charged_cents, created_at_utc,
             start_mileage_km, end_mileage_km, notes
      FROM bookings
      """;

  private final Database database;

  /** Constructs booking repository backed by {@code database}. */
  public BookingRepository(Database database) {
    this.database = Objects.requireNonNull(database, "database must not be null");
  }

  /** Lists all reservations ordered by newest first. */
  public List<Booking> findAll() {
    try (Connection conn = database.openConnection();
        PreparedStatement ps = conn.prepareStatement(SELECT_COLS + " ORDER BY id DESC");
        ResultSet rs = ps.executeQuery()) {
      List<Booking> list = new ArrayList<>();
      while (rs.next()) {
        list.add(mapRow(rs));
      }
      return List.copyOf(list);
    } catch (SQLException ex) {
      throw new RentalException("Failed listing bookings", ex);
    }
  }

  /** Finds a booking by database id. */
  public Optional<Booking> findById(long id) {
    try (Connection conn = database.openConnection()) {
      return findByIdInConn(conn, id);
    } catch (SQLException ex) {
      throw new RentalException("Failed finding booking #" + id, ex);
    }
  }

  /** Finds active ({@code BOOKED}) reservations for {@code vehicleId}. */
  public List<Booking> findActiveByVehicle(long vehicleId) {
    try (Connection conn = database.openConnection()) {
      return findActiveByVehicleInConn(conn, vehicleId);
    } catch (SQLException ex) {
      throw new RentalException("Failed loading active bookings for vehicle #" + vehicleId, ex);
    }
  }

  List<Booking> findActiveByVehicleInConn(Connection conn, long vehicleId) throws SQLException {
    try (PreparedStatement ps =
        conn.prepareStatement(
            SELECT_COLS + " WHERE vehicle_id = ? AND status = 'BOOKED' ORDER BY start_date ASC")) {
      ps.setLong(1, vehicleId);
      try (ResultSet rs = ps.executeQuery()) {
        List<Booking> list = new ArrayList<>();
        while (rs.next()) {
          list.add(mapRow(rs));
        }
        return list;
      }
    }
  }

  Optional<Booking> findByIdInConn(Connection conn, long id) throws SQLException {
    try (PreparedStatement ps = conn.prepareStatement(SELECT_COLS + " WHERE id = ?")) {
      ps.setLong(1, id);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
      }
    }
  }

  Booking insertBookedInConn(Connection conn, Booking draft) throws SQLException {
    try (PreparedStatement ps =
        conn.prepareStatement(
            """
            INSERT INTO bookings (
              vehicle_id, customer_id, start_date, end_date, status,
              base_quote_cents, deposit_cents, late_fee_cents, damage_fee_cents,
              cancellation_fee_cents, total_charged_cents, created_at_utc,
              start_mileage_km, end_mileage_km, notes
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
            Statement.RETURN_GENERATED_KEYS)) {
      ps.setLong(1, draft.vehicleId());
      ps.setLong(2, draft.customerId());
      ps.setString(3, draft.startDate().toString());
      ps.setString(4, draft.endDate().toString());
      ps.setString(5, draft.status().name());
      ps.setLong(6, draft.baseQuoteCents());
      ps.setLong(7, draft.depositCents());
      ps.setLong(8, draft.lateFeeCents());
      ps.setLong(9, draft.damageFeeCents());
      ps.setLong(10, draft.cancellationFeeCents());
      ps.setLong(11, draft.totalChargedCents());
      ps.setString(12, draft.createdAtUtc().toString());
      if (draft.startMileageKm() != null) {
        ps.setInt(13, draft.startMileageKm());
      } else {
        ps.setNull(13, Types.INTEGER);
      }
      if (draft.endMileageKm() != null) {
        ps.setInt(14, draft.endMileageKm());
      } else {
        ps.setNull(14, Types.INTEGER);
      }
      ps.setString(15, draft.notes());
      ps.executeUpdate();
      try (ResultSet keys = ps.getGeneratedKeys()) {
        if (!keys.next()) {
          throw new RentalException("Failed retrieving generated booking id");
        }
        long id = keys.getLong(1);
        return findByIdInConn(conn, id)
            .orElseThrow(() -> new RentalException("Failed reloading created booking #" + id));
      }
    }
  }

  void updateSettlementInConn(
      Connection conn,
      long bookingId,
      BookingStatus status,
      long lateFeeCents,
      long damageFeeCents,
      long cancellationFeeCents,
      long totalChargedCents,
      Integer endMileageKm,
      String notes)
      throws SQLException {
    try (PreparedStatement ps =
        conn.prepareStatement(
            """
            UPDATE bookings
            SET status = ?, late_fee_cents = ?, damage_fee_cents = ?,
                cancellation_fee_cents = ?, total_charged_cents = ?,
                end_mileage_km = ?, notes = ?
            WHERE id = ?
            """)) {
      ps.setString(1, status.name());
      ps.setLong(2, lateFeeCents);
      ps.setLong(3, damageFeeCents);
      ps.setLong(4, cancellationFeeCents);
      ps.setLong(5, totalChargedCents);
      if (endMileageKm != null) {
        ps.setInt(6, endMileageKm);
      } else {
        ps.setNull(6, Types.INTEGER);
      }
      ps.setString(7, notes == null ? "" : notes.trim());
      ps.setLong(8, bookingId);
      ps.executeUpdate();
    }
  }

  private static Booking mapRow(ResultSet rs) throws SQLException {
    Integer startKm = rs.getObject(14) == null ? null : rs.getInt(14);
    Integer endKm = rs.getObject(15) == null ? null : rs.getInt(15);
    return new Booking(
        rs.getLong(1),
        rs.getLong(2),
        rs.getLong(3),
        LocalDate.parse(rs.getString(4)),
        LocalDate.parse(rs.getString(5)),
        BookingStatus.valueOf(rs.getString(6)),
        rs.getLong(7),
        rs.getLong(8),
        rs.getLong(9),
        rs.getLong(10),
        rs.getLong(11),
        rs.getLong(12),
        Instant.parse(rs.getString(13)),
        startKm,
        endKm,
        rs.getString(16));
  }
}
