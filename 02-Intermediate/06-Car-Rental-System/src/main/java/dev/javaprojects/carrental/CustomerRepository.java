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

/** Persistence repository managing registered customers in SQLite. */
public final class CustomerRepository {
  private final Database database;

  /** Constructs customer repository backed by {@code database}. */
  public CustomerRepository(Database database) {
    this.database = Objects.requireNonNull(database, "database must not be null");
  }

  /** Registers a new customer inside a transaction and rejects duplicate licenses. */
  public Customer create(String licenseNo, String name, String phone) {
    Customer clean = new Customer(0L, licenseNo, name, phone);
    return database.inTransaction(
        conn -> {
          if (licenseExists(conn, clean.licenseNo())) {
            throw new RentalException(
                "Duplicate driver license number: " + clean.licenseNo());
          }
          long id;
          try (PreparedStatement ps =
              conn.prepareStatement(
                  "INSERT INTO customers (license_no, name, phone) VALUES (?, ?, ?)",
                  Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, clean.licenseNo());
            ps.setString(2, clean.name());
            ps.setString(3, clean.phone());
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
              if (!keys.next()) {
                throw new RentalException("Failed retrieving generated customer id");
              }
              id = keys.getLong(1);
            }
          }
          return new Customer(id, clean.licenseNo(), clean.name(), clean.phone());
        });
  }

  /** Lists all customers ordered by id. */
  public List<Customer> findAll() {
    try (Connection conn = database.openConnection();
        PreparedStatement ps =
            conn.prepareStatement(
                "SELECT id, license_no, name, phone FROM customers ORDER BY id ASC");
        ResultSet rs = ps.executeQuery()) {
      List<Customer> list = new ArrayList<>();
      while (rs.next()) {
        list.add(new Customer(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4)));
      }
      return List.copyOf(list);
    } catch (SQLException ex) {
      throw new RentalException("Failed listing customers", ex);
    }
  }

  /** Finds a customer by id. */
  public Optional<Customer> findById(long id) {
    try (Connection conn = database.openConnection()) {
      return findByIdInConn(conn, id);
    } catch (SQLException ex) {
      throw new RentalException("Failed querying customer #" + id, ex);
    }
  }

  Optional<Customer> findByIdInConn(Connection conn, long id) throws SQLException {
    try (PreparedStatement ps =
        conn.prepareStatement("SELECT id, license_no, name, phone FROM customers WHERE id = ?")) {
      ps.setLong(1, id);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next()
            ? Optional.of(
                new Customer(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4)))
            : Optional.empty();
      }
    }
  }

  private boolean licenseExists(Connection conn, String licenseNo) throws SQLException {
    try (PreparedStatement ps =
        conn.prepareStatement("SELECT 1 FROM customers WHERE license_no = ?")) {
      ps.setString(1, licenseNo);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next();
      }
    }
  }
}
