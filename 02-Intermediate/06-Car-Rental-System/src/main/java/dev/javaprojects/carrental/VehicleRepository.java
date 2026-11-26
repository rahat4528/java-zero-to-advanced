package dev.javaprojects.carrental;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Persistence repository managing polymorphic fleet vehicles in SQLite. */
public final class VehicleRepository {
  private final Database database;

  /** Constructs repository bound to {@code database}. */
  public VehicleRepository(Database database) {
    this.database = Objects.requireNonNull(database, "database must not be null");
  }

  /** Inserts a new fleet vehicle into SQLite and returns the persisted polymorphic instance. */
  public Vehicle create(VehicleType type, String plate, String model, int mileageKm) {
    Vehicle probe = Vehicle.of(0L, type, plate, model, mileageKm);
    return database.inTransaction(
        conn -> {
          if (plateExists(conn, probe.plate())) {
            throw new RentalException("Duplicate vehicle plate: " + probe.plate());
          }
          long id;
          try (PreparedStatement ps =
              conn.prepareStatement(
                  "INSERT INTO vehicles (plate, type, model, mileage_km) VALUES (?, ?, ?, ?)",
                  Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, probe.plate());
            ps.setString(2, probe.type().name());
            ps.setString(3, probe.model());
            ps.setInt(4, probe.mileageKm());
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
              if (!keys.next()) {
                throw new RentalException("Failed retrieving generated vehicle id");
              }
              id = keys.getLong(1);
            }
          }
          return Vehicle.of(id, probe.type(), probe.plate(), probe.model(), probe.mileageKm());
        });
  }

  /** Lists all vehicles sorted by id. */
  public List<Vehicle> findAll() {
    try (Connection conn = database.openConnection();
        PreparedStatement ps =
            conn.prepareStatement(
                "SELECT id, type, plate, model, mileage_km FROM vehicles ORDER BY id ASC");
        ResultSet rs = ps.executeQuery()) {
      List<Vehicle> list = new ArrayList<>();
      while (rs.next()) {
        list.add(mapRow(rs));
      }
      return List.copyOf(list);
    } catch (SQLException ex) {
      throw new RentalException("Failed listing vehicles", ex);
    }
  }

  /** Finds a vehicle by database id using an existing transactional connection or fresh one. */
  public Optional<Vehicle> findById(long id) {
    try (Connection conn = database.openConnection()) {
      return findByIdInConn(conn, id);
    } catch (SQLException ex) {
      throw new RentalException("Failed querying vehicle #" + id, ex);
    }
  }

  Optional<Vehicle> findByIdInConn(Connection conn, long id) throws SQLException {
    try (PreparedStatement ps =
        conn.prepareStatement(
            "SELECT id, type, plate, model, mileage_km FROM vehicles WHERE id = ?")) {
      ps.setLong(1, id);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
      }
    }
  }

  void updateMileageInConn(Connection conn, long vehicleId, int newMileageKm) throws SQLException {
    try (PreparedStatement ps =
        conn.prepareStatement("UPDATE vehicles SET mileage_km = ? WHERE id = ?")) {
      ps.setInt(1, newMileageKm);
      ps.setLong(2, vehicleId);
      ps.executeUpdate();
    }
  }

  private boolean plateExists(Connection conn, String plate) throws SQLException {
    try (PreparedStatement ps = conn.prepareStatement("SELECT 1 FROM vehicles WHERE plate = ?")) {
      ps.setString(1, plate);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next();
      }
    }
  }

  private static Vehicle mapRow(ResultSet rs) throws SQLException {
    return Vehicle.of(
        rs.getLong(1),
        VehicleType.valueOf(rs.getString(2)),
        rs.getString(3),
        rs.getString(4),
        rs.getInt(5));
  }
}
