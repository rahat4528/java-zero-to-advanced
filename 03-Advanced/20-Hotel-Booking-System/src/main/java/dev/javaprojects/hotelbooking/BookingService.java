package dev.javaprojects.hotelbooking;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Concurrency-safe hotel booking, modification, maintenance block, payment, and KPI engine
 * enforcing half-open {@code [checkIn, checkOut)} intervals and Front-Desk vs Manager RBAC.
 */
public final class BookingService {

  /** Staff RBAC tier controlling overrides, maintenance locks, and rate adjustments. */
  public enum StaffRole {
    FRONT_DESK,
    MANAGER
  }

  /** Reservation lifecycle status. */
  public enum ReservationStatus {
    CONFIRMED,
    CHECKED_IN,
    CHECKED_OUT,
    CANCELLED
  }

  /** Persisted hotel room descriptor. */
  public record Room(long id, String roomNumber, String roomType, long baseRateCents) {}

  /** Persisted reservation entry. */
  public record Reservation(
      long id,
      long roomId,
      String guestName,
      LocalDate checkInDate,
      LocalDate checkOutDate,
      ReservationStatus status,
      long invoiceTotalCents,
      int discountPct,
      long taxCents,
      long refundCents) {}

  /** Hotel KPI snapshot over a date range {@code [fromDate, toDate)}. */
  public record HotelKpis(
      int availableRoomNights,
      int occupiedRoomNights,
      double occupancyPercent,
      long roomRevenueCents,
      double adrCents,
      double revparCents,
      boolean invoicesMatchPayments) {}

  private static final int FRONT_DESK_MAX_DISCOUNT_PCT = 15;

  private final Database database;
  private final PricingService pricing;
  private final Clock clock;

  /** Constructs booking service wired to SQLite DB, pricing engine, and injected clock. */
  public BookingService(Database database, PricingService pricing, Clock clock) {
    this.database = Objects.requireNonNull(database, "database");
    this.pricing = Objects.requireNonNull(pricing, "pricing");
    this.clock = Objects.requireNonNull(clock, "clock");
  }

  /** Creates a hotel room (Manager only). */
  public long addRoom(StaffRole role, String roomNumber, String roomType, long baseRateCents) {
    requireManager(role, "Only MANAGER may create rooms.");
    if (roomNumber == null || roomNumber.isBlank() || baseRateCents <= 0) {
      throw new HotelException(HotelException.ErrorCode.VALIDATION, "Invalid room configuration.");
    }
    return runImmediate(
        conn -> {
          try (PreparedStatement ps =
              conn.prepareStatement(
                  "INSERT INTO rooms(room_number, room_type, base_rate_cents) VALUES (?, ?, ?)",
                  Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, roomNumber.trim());
            ps.setString(2, roomType == null ? "Standard" : roomType.trim());
            ps.setLong(3, baseRateCents);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
              keys.next();
              return keys.getLong(1);
            }
          }
        });
  }

  /** Creates a room maintenance block (Manager only) if no active bookings overlap. */
  public long addMaintenanceBlock(
      StaffRole role, long roomId, LocalDate startDate, LocalDate endDate, String reason) {
    requireManager(role, "Only MANAGER may schedule maintenance blocks.");
    validateHalfOpenRange(startDate, endDate);
    return runImmediate(
        conn -> {
          loadRoom(conn, roomId);
          if (hasBookingConflict(conn, roomId, startDate, endDate, -1L)) {
            throw new HotelException(
                HotelException.ErrorCode.CONFLICT,
                "Active reservation conflicts with maintenance window.");
          }
          try (PreparedStatement ps =
              conn.prepareStatement(
                  "INSERT INTO maintenance_blocks(room_id, start_date, end_date, reason) "
                      + "VALUES (?, ?, ?, ?)",
                  Statement.RETURN_GENERATED_KEYS)) {
            ps.setLong(1, roomId);
            ps.setString(2, startDate.toString());
            ps.setString(3, endDate.toString());
            ps.setString(4, reason == null ? "Maintenance" : reason.trim());
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
              keys.next();
              return keys.getLong(1);
            }
          }
        });
  }

  /**
   * Reserves {@code [checkIn, checkOut)} atomically inside {@code BEGIN IMMEDIATE} preventing race
   * double bookings and maintenance overlaps, recording matching initial payment.
   */
  public Reservation createReservation(
      StaffRole role,
      long roomId,
      String guestName,
      LocalDate checkIn,
      LocalDate checkOut,
      int discountPct,
      boolean collectFullPayment) {
    Objects.requireNonNull(role, "role");
    validateHalfOpenRange(checkIn, checkOut);
    if (guestName == null || guestName.isBlank()) {
      throw new HotelException(HotelException.ErrorCode.VALIDATION, "Guest name required.");
    }
    if (discountPct > FRONT_DESK_MAX_DISCOUNT_PCT && role != StaffRole.MANAGER) {
      throw new HotelException(
          HotelException.ErrorCode.UNAUTHORIZED,
          "Discounts above 15% require MANAGER authorization.");
    }

    return runImmediate(
        conn -> {
          Room room = loadRoom(conn, roomId);
          ensureNoConflicts(conn, roomId, checkIn, checkOut, -1L);
          PricingService.PriceBreakdown price =
              pricing.calculateStay(room.baseRateCents(), checkIn, checkOut, discountPct);
          String now = Instant.now(clock).toString();

          long resId;
          try (PreparedStatement ins =
              conn.prepareStatement(
                  "INSERT INTO reservations(room_id, guest_name, check_in_date, check_out_date, "
                      + "status, invoice_total_cents, discount_pct, tax_cents, created_by_role, "
                      + "created_at_utc) VALUES (?, ?, ?, ?, 'CONFIRMED', ?, ?, ?, ?, ?)",
                  Statement.RETURN_GENERATED_KEYS)) {
            ins.setLong(1, roomId);
            ins.setString(2, guestName.trim());
            ins.setString(3, checkIn.toString());
            ins.setString(4, checkOut.toString());
            ins.setLong(5, price.totalInvoiceCents());
            ins.setInt(6, discountPct);
            ins.setLong(7, price.taxCents());
            ins.setString(8, role.name());
            ins.setString(9, now);
            ins.executeUpdate();
            try (ResultSet keys = ins.getGeneratedKeys()) {
              keys.next();
              resId = keys.getLong(1);
            }
          }
          if (collectFullPayment && price.totalInvoiceCents() > 0) {
            recordPaymentRow(conn, resId, price.totalInvoiceCents(), "PAYMENT", now);
          }
          return loadReservation(conn, resId);
        });
  }

  /** Modifies stay room or dates re-checking conflicts cleanly while excluding {@code reservationId}. */
  public Reservation modifyReservation(
      StaffRole role,
      long reservationId,
      long newRoomId,
      LocalDate newCheckIn,
      LocalDate newCheckOut) {
    Objects.requireNonNull(role, "role");
    validateHalfOpenRange(newCheckIn, newCheckOut);

    return runImmediate(
        conn -> {
          Reservation existing = loadReservation(conn, reservationId);
          if (existing.status() == ReservationStatus.CANCELLED
              || existing.status() == ReservationStatus.CHECKED_OUT) {
            throw new HotelException(
                HotelException.ErrorCode.VALIDATION, "Cannot modify cancelled or checked-out booking.");
          }
          Room room = loadRoom(conn, newRoomId);
          ensureNoConflicts(conn, newRoomId, newCheckIn, newCheckOut, reservationId);
          PricingService.PriceBreakdown newPrice =
              pricing.calculateStay(
                  room.baseRateCents(), newCheckIn, newCheckOut, existing.discountPct());

          long oldPaid = computeNetPaid(conn, reservationId);
          long delta = newPrice.totalInvoiceCents() - oldPaid;
          String now = Instant.now(clock).toString();
          try (PreparedStatement upd =
              conn.prepareStatement(
                  "UPDATE reservations SET room_id = ?, check_in_date = ?, check_out_date = ?, "
                      + "invoice_total_cents = ?, tax_cents = ? WHERE id = ?")) {
            upd.setLong(1, newRoomId);
            upd.setString(2, newCheckIn.toString());
            upd.setString(3, newCheckOut.toString());
            upd.setLong(4, newPrice.totalInvoiceCents());
            upd.setLong(5, newPrice.taxCents());
            upd.setLong(6, reservationId);
            upd.executeUpdate();
          }
          if (delta > 0) {
            recordPaymentRow(conn, reservationId, delta, "PAYMENT", now);
          } else if (delta < 0) {
            recordPaymentRow(conn, reservationId, -delta, "REFUND", now);
          }
          return loadReservation(conn, reservationId);
        });
  }

  /** Cancels a booking evaluating {@code 72:00}/{@code 24:00} refund tier against injected clock. */
  public PricingService.CancellationQuote cancelReservation(StaffRole role, long reservationId) {
    Objects.requireNonNull(role, "role");
    return runImmediate(
        conn -> {
          Reservation existing = loadReservation(conn, reservationId);
          if (existing.status() == ReservationStatus.CANCELLED) {
            throw new HotelException(
                HotelException.ErrorCode.VALIDATION, "Reservation already cancelled.");
          }
          Instant nowInstant = Instant.now(clock);
          PricingService.CancellationQuote quote =
              pricing.evaluateCancellation(
                  existing.invoiceTotalCents(), existing.checkInDate(), nowInstant);

          // Adjust net invoice cleanly to cancellation fee kept so invoice == net payments invariant holds
          try (PreparedStatement upd =
              conn.prepareStatement(
                  "UPDATE reservations SET status = 'CANCELLED', cancelled_at_utc = ?, "
                      + "refund_cents = ?, invoice_total_cents = ? WHERE id = ?")) {
            upd.setString(1, nowInstant.toString());
            upd.setLong(2, quote.refundCents());
            upd.setLong(3, quote.feeCents());
            upd.setLong(4, reservationId);
            upd.executeUpdate();
          }
          long netPaid = computeNetPaid(conn, reservationId);
          long refundDue = Math.min(netPaid, quote.refundCents());
          if (refundDue > 0) {
            recordPaymentRow(conn, reservationId, refundDue, "REFUND", nowInstant.toString());
          }
          return quote;
        });
  }

  /** Checks guest in or out updating room status cleanly. */
  public void updateCheckInOut(long reservationId, ReservationStatus nextStatus) {
    if (nextStatus != ReservationStatus.CHECKED_IN && nextStatus != ReservationStatus.CHECKED_OUT) {
      throw new HotelException(HotelException.ErrorCode.VALIDATION, "Invalid check-in/out target status.");
    }
    runImmediate(
        conn -> {
          loadReservation(conn, reservationId);
          try (PreparedStatement ps =
              conn.prepareStatement("UPDATE reservations SET status = ? WHERE id = ?")) {
            ps.setString(1, nextStatus.name());
            ps.setLong(2, reservationId);
            ps.executeUpdate();
          }
          return null;
        });
  }

  /** Lists all rooms cleanly sorted by room number. */
  public List<Room> listRooms() {
    List<Room> rooms = new ArrayList<>();
    try (Connection conn = database.openConnection();
        PreparedStatement ps =
            conn.prepareStatement(
                "SELECT id, room_number, room_type, base_rate_cents FROM rooms ORDER BY room_number ASC");
        ResultSet rs = ps.executeQuery()) {
      while (rs.next()) {
        rooms.add(new Room(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getLong(4)));
      }
      return List.copyOf(rooms);
    } catch (SQLException ex) {
      throw new HotelException(HotelException.ErrorCode.STORAGE, "Failed listing rooms", ex);
    }
  }

  /** Lists active reservations overlapping or within UI display window. */
  public List<Reservation> listReservations() {
    List<Reservation> list = new ArrayList<>();
    try (Connection conn = database.openConnection();
        PreparedStatement ps =
            conn.prepareStatement(
                "SELECT id, room_id, guest_name, check_in_date, check_out_date, status, "
                    + "invoice_total_cents, discount_pct, tax_cents, refund_cents "
                    + "FROM reservations ORDER BY id ASC");
        ResultSet rs = ps.executeQuery()) {
      while (rs.next()) {
        list.add(readReservation(rs));
      }
      return List.copyOf(list);
    } catch (SQLException ex) {
      throw new HotelException(HotelException.ErrorCode.STORAGE, "Failed listing reservations", ex);
    }
  }

  /** Returns true when a room has a maintenance block covering {@code nightDate}. */
  public boolean isUnderMaintenance(long roomId, LocalDate nightDate) {
    try (Connection conn = database.openConnection();
        PreparedStatement ps =
            conn.prepareStatement(
                "SELECT 1 FROM maintenance_blocks WHERE room_id = ? AND start_date <= ? AND end_date > ?")) {
      ps.setLong(1, roomId);
      ps.setString(2, nightDate.toString());
      ps.setString(3, nightDate.toString());
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next();
      }
    } catch (SQLException ex) {
      throw new HotelException(HotelException.ErrorCode.STORAGE, "Maintenance lookup error", ex);
    }
  }

  /** Computes Occupancy %, ADR, RevPAR, and verifies global invoice == net payments over {@code [start, end)}. */
  public HotelKpis computeKpis(LocalDate windowStart, LocalDate windowEnd) {
    validateHalfOpenRange(windowStart, windowEnd);
    int windowDays = (int) java.time.temporal.ChronoUnit.DAYS.between(windowStart, windowEnd);
    List<Room> rooms = listRooms();
    int availableRoomNights = rooms.size() * windowDays;

    int occupiedNights = 0;
    long preTaxRoomRevenueCents = 0L;

    try (Connection conn = database.openConnection()) {
      try (PreparedStatement ps =
          conn.prepareStatement(
              "SELECT id, room_id, guest_name, check_in_date, check_out_date, status, "
                  + "invoice_total_cents, discount_pct, tax_cents, refund_cents "
                  + "FROM reservations WHERE status IN ('CONFIRMED','CHECKED_IN','CHECKED_OUT')")) {
        try (ResultSet rs = ps.executeQuery()) {
          while (rs.next()) {
            Reservation r = readReservation(rs);
            LocalDate ovStart = r.checkInDate().isAfter(windowStart) ? r.checkInDate() : windowStart;
            LocalDate ovEnd = r.checkOutDate().isBefore(windowEnd) ? r.checkOutDate() : windowEnd;
            if (!ovEnd.isAfter(ovStart)) {
              continue;
            }
            int overlapNights = (int) java.time.temporal.ChronoUnit.DAYS.between(ovStart, ovEnd);
            int totalStayNights =
                (int) java.time.temporal.ChronoUnit.DAYS.between(r.checkInDate(), r.checkOutDate());
            occupiedNights += overlapNights;
            long fullRoomPreTax = r.invoiceTotalCents() - r.taxCents();
            long prorated =
                totalStayNights == overlapNights
                    ? fullRoomPreTax
                    : (fullRoomPreTax * overlapNights) / Math.max(1, totalStayNights);
            preTaxRoomRevenueCents += prorated;
          }
        }
      }

      boolean invoicesBalanced = true;
      try (PreparedStatement chk =
              conn.prepareStatement(
                  "SELECT r.id, r.invoice_total_cents, "
                      + "COALESCE(SUM(CASE WHEN p.kind='PAYMENT' THEN p.amount_cents ELSE -p.amount_cents END), 0) "
                      + "FROM reservations r LEFT JOIN payments p ON p.reservation_id = r.id "
                      + "GROUP BY r.id, r.invoice_total_cents");
          ResultSet rs = chk.executeQuery()) {
        while (rs.next()) {
          if (rs.getLong(2) != rs.getLong(3)) {
            invoicesBalanced = false;
            break;
          }
        }
      }

      double occupancyPct =
          availableRoomNights == 0 ? 0.0 : (occupiedNights * 100.0) / availableRoomNights;
      double adrCents =
          occupiedNights == 0 ? 0.0 : (double) preTaxRoomRevenueCents / occupiedNights;
      double revparCents =
          availableRoomNights == 0 ? 0.0 : (double) preTaxRoomRevenueCents / availableRoomNights;
      return new HotelKpis(
          availableRoomNights,
          occupiedNights,
          occupancyPct,
          preTaxRoomRevenueCents,
          adrCents,
          revparCents,
          invoicesBalanced);
    } catch (SQLException ex) {
      throw new HotelException(HotelException.ErrorCode.STORAGE, "KPI calculation failed", ex);
    }
  }

  private void ensureNoConflicts(
      Connection conn, long roomId, LocalDate checkIn, LocalDate checkOut, long excludeResId)
      throws SQLException {
    if (hasMaintenanceConflict(conn, roomId, checkIn, checkOut)) {
      throw new HotelException(
          HotelException.ErrorCode.MAINTENANCE_BLOCKED,
          "Room is blocked for maintenance during " + checkIn + ".." + checkOut);
    }
    if (hasBookingConflict(conn, roomId, checkIn, checkOut, excludeResId)) {
      throw new HotelException(
          HotelException.ErrorCode.CONFLICT,
          "Double booking rejected: overlap on room #" + roomId + " for " + checkIn + ".." + checkOut);
    }
  }

  private static boolean hasBookingConflict(
      Connection conn, long roomId, LocalDate start, LocalDate end, long excludeResId)
      throws SQLException {
    try (PreparedStatement ps =
        conn.prepareStatement(
            "SELECT 1 FROM reservations WHERE room_id = ? AND id != ? "
                + "AND status IN ('CONFIRMED', 'CHECKED_IN') "
                + "AND check_in_date < ? AND check_out_date > ?")) {
      ps.setLong(1, roomId);
      ps.setLong(2, excludeResId);
      ps.setString(3, end.toString());
      ps.setString(4, start.toString());
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next();
      }
    }
  }

  private static boolean hasMaintenanceConflict(
      Connection conn, long roomId, LocalDate start, LocalDate end) throws SQLException {
    try (PreparedStatement ps =
        conn.prepareStatement(
            "SELECT 1 FROM maintenance_blocks WHERE room_id = ? "
                + "AND start_date < ? AND end_date > ?")) {
      ps.setLong(1, roomId);
      ps.setString(2, end.toString());
      ps.setString(3, start.toString());
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next();
      }
    }
  }

  private static void recordPaymentRow(
      Connection conn, long resId, long amountCents, String kind, String nowUtc)
      throws SQLException {
    try (PreparedStatement ps =
        conn.prepareStatement(
            "INSERT INTO payments(reservation_id, amount_cents, kind, recorded_at_utc) "
                + "VALUES (?, ?, ?, ?)")) {
      ps.setLong(1, resId);
      ps.setLong(2, amountCents);
      ps.setString(3, kind);
      ps.setString(4, nowUtc);
      ps.executeUpdate();
    }
  }

  private static long computeNetPaid(Connection conn, long resId) throws SQLException {
    try (PreparedStatement ps =
        conn.prepareStatement(
            "SELECT COALESCE(SUM(CASE WHEN kind='PAYMENT' THEN amount_cents ELSE -amount_cents END), 0) "
                + "FROM payments WHERE reservation_id = ?")) {
      ps.setLong(1, resId);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next() ? rs.getLong(1) : 0L;
      }
    }
  }

  private static Room loadRoom(Connection conn, long roomId) throws SQLException {
    try (PreparedStatement ps =
        conn.prepareStatement(
            "SELECT id, room_number, room_type, base_rate_cents FROM rooms WHERE id = ?")) {
      ps.setLong(1, roomId);
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next()) {
          throw new HotelException(HotelException.ErrorCode.NOT_FOUND, "Room not found: " + roomId);
        }
        return new Room(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getLong(4));
      }
    }
  }

  private static Reservation loadReservation(Connection conn, long resId) throws SQLException {
    try (PreparedStatement ps =
        conn.prepareStatement(
            "SELECT id, room_id, guest_name, check_in_date, check_out_date, status, "
                + "invoice_total_cents, discount_pct, tax_cents, refund_cents "
                + "FROM reservations WHERE id = ?")) {
      ps.setLong(1, resId);
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next()) {
          throw new HotelException(
              HotelException.ErrorCode.NOT_FOUND, "Reservation not found: " + resId);
        }
        return readReservation(rs);
      }
    }
  }

  private static Reservation readReservation(ResultSet rs) throws SQLException {
    return new Reservation(
        rs.getLong(1),
        rs.getLong(2),
        rs.getString(3),
        LocalDate.parse(rs.getString(4)),
        LocalDate.parse(rs.getString(5)),
        ReservationStatus.valueOf(rs.getString(6)),
        rs.getLong(7),
        rs.getInt(8),
        rs.getLong(9),
        rs.getLong(10));
  }

  private static void validateHalfOpenRange(LocalDate start, LocalDate end) {
    if (start == null || end == null || !end.isAfter(start)) {
      throw new HotelException(
          HotelException.ErrorCode.VALIDATION,
          "Date range [start, end) requires non-null dates with end > start.");
    }
  }

  private static void requireManager(StaffRole role, String msg) {
    if (role != StaffRole.MANAGER) {
      throw new HotelException(HotelException.ErrorCode.UNAUTHORIZED, msg);
    }
  }

  private <T> T runImmediate(SqlWork<T> work) {
    for (int attempt = 0; attempt < 40; attempt++) {
      try (Connection conn = database.openConnection();
          Statement st = conn.createStatement()) {
        st.execute("BEGIN IMMEDIATE");
        try {
          T res = work.run(conn);
          st.execute("COMMIT");
          return res;
        } catch (Throwable ex) {
          try {
            st.execute("ROLLBACK");
          } catch (SQLException ignored) {
            // Rollback cleanup.
          }
          if (ex instanceof HotelException he) {
            throw he;
          }
          if (ex instanceof SQLException sqlEx && isBusy(sqlEx) && attempt < 39) {
            sleepBriefly(attempt);
            continue;
          }
          if (ex instanceof SQLException sqlEx) {
            throw new HotelException(HotelException.ErrorCode.STORAGE, "SQLite error", sqlEx);
          }
          throw new HotelException(HotelException.ErrorCode.STORAGE, "Transaction failure", ex);
        }
      } catch (SQLException ex) {
        if (isBusy(ex) && attempt < 39) {
          sleepBriefly(attempt);
          continue;
        }
        throw new HotelException(HotelException.ErrorCode.STORAGE, "Failed starting TX", ex);
      }
    }
    throw new HotelException(HotelException.ErrorCode.STORAGE, "SQLite locked after retries");
  }

  private static boolean isBusy(SQLException ex) {
    String m = ex.getMessage();
    return m != null && (m.contains("SQLITE_BUSY") || m.contains("database is locked"));
  }

  private static void sleepBriefly(int attempt) {
    try {
      Thread.sleep(Math.min(25L, 2L + attempt));
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new HotelException(HotelException.ErrorCode.STORAGE, "Interrupted awaiting lock");
    }
  }

  @FunctionalInterface
  private interface SqlWork<T> {
    T run(Connection conn) throws SQLException;
  }
}
