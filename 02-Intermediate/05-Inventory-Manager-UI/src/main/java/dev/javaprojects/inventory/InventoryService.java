package dev.javaprojects.inventory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Pure domain/persistence service implementing inventory CRUD, atomic stock movements, valuation,
 * movement audits, and CSV import/export with zero UI dependencies.
 */
public final class InventoryService {
  private final Database database;
  private final Clock clock;

  /** Aggregated inventory dashboard metrics. */
  public record DashboardStats(
      int totalItems, int totalUnits, int lowStockCount, long totalValuationCents) {}

  /** Result summary for batch CSV import including exact 1-based line numbers for skipped rows. */
  public record CsvImportResult(int importedCount, List<String> errors) {
    /** Copies error list defensively. */
    public CsvImportResult {
      errors = List.copyOf(errors);
    }
  }

  /** Constructs a service bound to {@code database} and an injectable UTC {@code clock}. */
  public InventoryService(Database database, Clock clock) {
    this.database = Objects.requireNonNull(database, "database must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  /** Lists all available categories ordered alphabetically. */
  public List<Category> listCategories() {
    try (Connection conn = database.openConnection();
        PreparedStatement ps =
            conn.prepareStatement("SELECT id, name FROM categories ORDER BY name ASC");
        ResultSet rs = ps.executeQuery()) {
      List<Category> list = new ArrayList<>();
      while (rs.next()) {
        list.add(new Category(rs.getLong(1), rs.getString(2)));
      }
      return List.copyOf(list);
    } catch (SQLException ex) {
      throw new InventoryException("Failed to list categories", ex);
    }
  }

  /** Finds or creates a category by name inside a transaction. */
  public Category ensureCategory(String name) {
    if (name == null || name.isBlank()) {
      throw new InventoryException("Category name must not be blank");
    }
    String clean = name.trim();
    return database.inTransaction(conn -> ensureCategoryInConn(conn, clean));
  }

  /** Lists all inventory items joined with their category names ordered by SKU. */
  public List<InventoryItem> listItems() {
    String sql =
        """
        SELECT i.id, i.sku, i.name, i.category_id, c.name,
               i.unit_price_cents, i.quantity, i.reorder_level
        FROM items i
        JOIN categories c ON i.category_id = c.id
        ORDER BY i.sku ASC
        """;
    try (Connection conn = database.openConnection();
        PreparedStatement ps = conn.prepareStatement(sql);
        ResultSet rs = ps.executeQuery()) {
      List<InventoryItem> result = new ArrayList<>();
      while (rs.next()) {
        result.add(mapItem(rs));
      }
      return List.copyOf(result);
    } catch (SQLException ex) {
      throw new InventoryException("Failed to load inventory items", ex);
    }
  }

  /** Finds a single item by database id. */
  public Optional<InventoryItem> findById(long id) {
    try (Connection conn = database.openConnection()) {
      return findByIdInConn(conn, id);
    } catch (SQLException ex) {
      throw new InventoryException("Failed loading item #" + id, ex);
    }
  }

  /** Finds a single item by unique SKU (case-insensitive). */
  public Optional<InventoryItem> findBySku(String sku) {
    if (sku == null || sku.isBlank()) {
      return Optional.empty();
    }
    try (Connection conn = database.openConnection();
        PreparedStatement ps =
            conn.prepareStatement(
                """
                SELECT i.id, i.sku, i.name, i.category_id, c.name,
                       i.unit_price_cents, i.quantity, i.reorder_level
                FROM items i
                JOIN categories c ON i.category_id = c.id
                WHERE i.sku = ?
                """)) {
      ps.setString(1, sku.trim());
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next() ? Optional.of(mapItem(rs)) : Optional.empty();
      }
    } catch (SQLException ex) {
      throw new InventoryException("Failed querying SKU " + sku, ex);
    }
  }

  /**
   * Creates an inventory item and, when {@code initialQuantity > 0}, atomically logs the opening
   * movement in {@code stock_movements} so movement totals always equal item quantity.
   */
  public InventoryItem addItem(
      String sku,
      String name,
      String categoryName,
      long unitPriceCents,
      int initialQuantity,
      int reorderLevel) {
    validateFields(sku, name, categoryName, unitPriceCents, initialQuantity, reorderLevel);
    String cleanSku = sku.trim();
    String cleanName = name.trim();
    String cleanCat = categoryName.trim();
    Instant now = clock.instant();

    return database.inTransaction(
        conn -> {
          if (skuExists(conn, cleanSku, -1L)) {
            throw new InventoryException("Duplicate SKU already exists: " + cleanSku);
          }
          Category cat = ensureCategoryInConn(conn, cleanCat);
          long itemId;
          try (PreparedStatement insertItem =
              conn.prepareStatement(
                  """
                  INSERT INTO items (sku, name, category_id, unit_price_cents, quantity,
                                     reorder_level)
                  VALUES (?, ?, ?, ?, ?, ?)
                  """,
                  Statement.RETURN_GENERATED_KEYS)) {
            insertItem.setString(1, cleanSku);
            insertItem.setString(2, cleanName);
            insertItem.setLong(3, cat.id());
            insertItem.setLong(4, unitPriceCents);
            insertItem.setInt(5, initialQuantity);
            insertItem.setInt(6, reorderLevel);
            insertItem.executeUpdate();
            try (ResultSet keys = insertItem.getGeneratedKeys()) {
              if (!keys.next()) {
                throw new InventoryException("Failed retrieving generated item id");
              }
              itemId = keys.getLong(1);
            }
          }
          if (initialQuantity > 0) {
            insertMovement(conn, itemId, initialQuantity, "Initial stock", now, "Item created");
          }
          return findByIdInConn(conn, itemId)
              .orElseThrow(() -> new InventoryException("Created item could not be reloaded"));
        });
  }

  /** Updates item metadata (SKU, name, category, unit price, reorder level) cleanly. */
  public InventoryItem updateItem(
      long itemId,
      String sku,
      String name,
      String categoryName,
      long unitPriceCents,
      int reorderLevel) {
    validateFields(sku, name, categoryName, unitPriceCents, 0, reorderLevel);
    String cleanSku = sku.trim();
    String cleanName = name.trim();
    String cleanCat = categoryName.trim();

    return database.inTransaction(
        conn -> {
          if (findByIdInConn(conn, itemId).isEmpty()) {
            throw new InventoryException("Item not found: #" + itemId);
          }
          if (skuExists(conn, cleanSku, itemId)) {
            throw new InventoryException("Duplicate SKU already exists: " + cleanSku);
          }
          Category cat = ensureCategoryInConn(conn, cleanCat);
          try (PreparedStatement ps =
              conn.prepareStatement(
                  """
                  UPDATE items
                  SET sku = ?, name = ?, category_id = ?, unit_price_cents = ?, reorder_level = ?
                  WHERE id = ?
                  """)) {
            ps.setString(1, cleanSku);
            ps.setString(2, cleanName);
            ps.setLong(3, cat.id());
            ps.setLong(4, unitPriceCents);
            ps.setInt(5, reorderLevel);
            ps.setLong(6, itemId);
            ps.executeUpdate();
          }
          return findByIdInConn(conn, itemId)
              .orElseThrow(() -> new InventoryException("Updated item missing: #" + itemId));
        });
  }

  /** Deletes an item and cascades all associated stock movements. */
  public boolean deleteItem(long itemId) {
    return database.inTransaction(
        conn -> {
          try (PreparedStatement ps = conn.prepareStatement("DELETE FROM items WHERE id = ?")) {
            ps.setLong(1, itemId);
            return ps.executeUpdate() > 0;
          }
        });
  }

  /**
   * Adjusts item stock atomically by {@code delta} ({@code >0} stock in, {@code <0} stock out),
   * updating {@code items.quantity} and inserting an audit row into {@code stock_movements} inside
   * ONE transaction. Rejects any movement that would reduce quantity below zero and rolls back.
   */
  public InventoryItem recordMovement(long itemId, int delta, String reason, String note) {
    if (delta == 0) {
      throw new InventoryException("Stock movement quantity cannot be zero");
    }
    if (reason == null || reason.isBlank()) {
      throw new InventoryException("Movement reason must not be blank");
    }
    String cleanReason = reason.trim();
    String cleanNote = note == null ? "" : note.trim();
    Instant now = clock.instant();

    return database.inTransaction(
        conn -> {
          InventoryItem current =
              findByIdInConn(conn, itemId)
                  .orElseThrow(() -> new InventoryException("Item not found: #" + itemId));
          long nextQtyLong = (long) current.quantity() + (long) delta;
          if (nextQtyLong < 0L) {
            throw new InventoryException(
                "Insufficient stock for "
                    + current.sku()
                    + ": available "
                    + current.quantity()
                    + ", requested change "
                    + delta);
          }
          int nextQty = Math.toIntExact(nextQtyLong);
          insertMovement(conn, itemId, delta, cleanReason, now, cleanNote);
          try (PreparedStatement upd =
              conn.prepareStatement("UPDATE items SET quantity = ? WHERE id = ?")) {
            upd.setInt(1, nextQty);
            upd.setLong(2, itemId);
            upd.executeUpdate();
          }
          return findByIdInConn(conn, itemId)
              .orElseThrow(() -> new InventoryException("Failed reloading updated item"));
        });
  }

  /** Returns chronological movement history for one item (newest first). */
  public List<StockMovement> movementsForItem(long itemId) {
    String sql =
        """
        SELECT id, item_id, delta, reason, ts_utc, note
        FROM stock_movements
        WHERE item_id = ?
        ORDER BY id DESC
        """;
    try (Connection conn = database.openConnection();
        PreparedStatement ps = conn.prepareStatement(sql)) {
      ps.setLong(1, itemId);
      try (ResultSet rs = ps.executeQuery()) {
        List<StockMovement> list = new ArrayList<>();
        while (rs.next()) {
          list.add(
              new StockMovement(
                  rs.getLong(1),
                  rs.getLong(2),
                  rs.getInt(3),
                  rs.getString(4),
                  Instant.parse(rs.getString(5)),
                  rs.getString(6)));
        }
        return List.copyOf(list);
      }
    } catch (SQLException ex) {
      throw new InventoryException("Failed loading movement history for item #" + itemId, ex);
    }
  }

  /** Sums all recorded stock movements for {@code itemId} using SQL aggregation. */
  public int movementSumForItem(long itemId) {
    try (Connection conn = database.openConnection();
        PreparedStatement ps =
            conn.prepareStatement(
                "SELECT COALESCE(SUM(delta), 0) FROM stock_movements WHERE item_id = ?")) {
      ps.setLong(1, itemId);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next() ? rs.getInt(1) : 0;
      }
    } catch (SQLException ex) {
      throw new InventoryException("Failed summing movements for item #" + itemId, ex);
    }
  }

  /** Computes summary counts and exact cents valuation across all inventory items. */
  public DashboardStats dashboardStats() {
    List<InventoryItem> items = listItems();
    int totalItems = items.size();
    int totalUnits = 0;
    int lowStockCount = 0;
    long totalValuationCents = 0L;
    for (InventoryItem item : items) {
      totalUnits = Math.addExact(totalUnits, item.quantity());
      if (item.isLowStock()) {
        lowStockCount++;
      }
      totalValuationCents = Math.addExact(totalValuationCents, item.totalValuationCents());
    }
    return new DashboardStats(totalItems, totalUnits, lowStockCount, totalValuationCents);
  }

  /** Exports all inventory items to a UTF-8 CSV file with header row. */
  public void exportCsv(Path csvPath) {
    Objects.requireNonNull(csvPath, "csvPath must not be null");
    List<InventoryItem> items = listItems();
    List<List<String>> rows = new ArrayList<>(items.size() + 1);
    rows.add(List.of("sku", "name", "category", "unit_price", "quantity", "reorder_level"));
    for (InventoryItem item : items) {
      rows.add(
          List.of(
              item.sku(),
              item.name(),
              item.categoryName(),
              new Money(item.unitPriceCents()).toPlainDecimal(),
              Integer.toString(item.quantity()),
              Integer.toString(item.reorderLevel())));
    }
    try {
      Path parent = csvPath.toAbsolutePath().normalize().getParent();
      if (parent != null) {
        Files.createDirectories(parent);
      }
      Files.writeString(csvPath, CsvCodec.encode(rows), StandardCharsets.UTF_8);
    } catch (IOException ex) {
      throw new InventoryException("Failed writing CSV export to " + csvPath, ex);
    }
  }

  /**
   * Imports inventory rows from UTF-8 CSV ({@code sku,name,category,unit_price,quantity,
   * reorder_level}), skipping invalid rows and reporting exact 1-based line numbers.
   */
  public CsvImportResult importCsv(Path csvPath) {
    Objects.requireNonNull(csvPath, "csvPath must not be null");
    List<String> lines;
    try {
      lines = Files.readAllLines(csvPath, StandardCharsets.UTF_8);
    } catch (IOException ex) {
      throw new InventoryException("Failed reading CSV file: " + csvPath, ex);
    }

    int imported = 0;
    List<String> errors = new ArrayList<>();
    for (int i = 0; i < lines.size(); i++) {
      int lineNumber = i + 1;
      String raw = lines.get(i);
      if (raw.isBlank()) {
        continue;
      }
      try {
        List<String> cols = CsvCodec.parseLine(raw);
        if (i == 0 && !cols.isEmpty() && "sku".equalsIgnoreCase(cols.get(0).trim())) {
          continue;
        }
        if (cols.size() != 6) {
          errors.add("Line " + lineNumber + ": expected 6 columns, found " + cols.size());
          continue;
        }
        String sku = cols.get(0).trim();
        String name = cols.get(1).trim();
        String category = cols.get(2).trim();
        Money price = Money.parseNonNegative(cols.get(3));
        int quantity = parseNonNegativeInt(cols.get(4), "quantity");
        int reorder = parseNonNegativeInt(cols.get(5), "reorder_level");
        addItem(sku, name, category, price.cents(), quantity, reorder);
        imported++;
      } catch (InventoryException ex) {
        errors.add("Line " + lineNumber + ": " + ex.getMessage());
      }
    }
    return new CsvImportResult(imported, errors);
  }

  private static int parseNonNegativeInt(String raw, String field) {
    if (raw == null || raw.isBlank()) {
      throw new InventoryException("Missing " + field);
    }
    try {
      int val = Integer.parseInt(raw.trim());
      if (val < 0) {
        throw new InventoryException(field + " cannot be negative: " + val);
      }
      return val;
    } catch (NumberFormatException ex) {
      throw new InventoryException("Invalid integer for " + field + ": " + raw, ex);
    }
  }

  private static void validateFields(
      String sku,
      String name,
      String categoryName,
      long unitPriceCents,
      int quantity,
      int reorderLevel) {
    if (sku == null || sku.isBlank()) {
      throw new InventoryException("SKU must not be blank");
    }
    if (name == null || name.isBlank()) {
      throw new InventoryException("Item name must not be blank");
    }
    if (categoryName == null || categoryName.isBlank()) {
      throw new InventoryException("Category must not be blank");
    }
    if (unitPriceCents < 0L) {
      throw new InventoryException("Unit price cannot be negative");
    }
    if (quantity < 0) {
      throw new InventoryException("Quantity cannot be negative");
    }
    if (reorderLevel < 0) {
      throw new InventoryException("Reorder level cannot be negative");
    }
  }

  private Category ensureCategoryInConn(Connection conn, String cleanName) throws SQLException {
    try (PreparedStatement ins =
        conn.prepareStatement("INSERT OR IGNORE INTO categories (name) VALUES (?)")) {
      ins.setString(1, cleanName);
      ins.executeUpdate();
    }
    try (PreparedStatement sel =
        conn.prepareStatement("SELECT id, name FROM categories WHERE name = ?")) {
      sel.setString(1, cleanName);
      try (ResultSet rs = sel.executeQuery()) {
        if (!rs.next()) {
          throw new InventoryException("Failed retrieving category: " + cleanName);
        }
        return new Category(rs.getLong(1), rs.getString(2));
      }
    }
  }

  private boolean skuExists(Connection conn, String sku, long excludeId) throws SQLException {
    try (PreparedStatement ps =
        conn.prepareStatement("SELECT 1 FROM items WHERE sku = ? AND id != ?")) {
      ps.setString(1, sku);
      ps.setLong(2, excludeId);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next();
      }
    }
  }

  private Optional<InventoryItem> findByIdInConn(Connection conn, long id) throws SQLException {
    try (PreparedStatement ps =
        conn.prepareStatement(
            """
            SELECT i.id, i.sku, i.name, i.category_id, c.name,
                   i.unit_price_cents, i.quantity, i.reorder_level
            FROM items i
            JOIN categories c ON i.category_id = c.id
            WHERE i.id = ?
            """)) {
      ps.setLong(1, id);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next() ? Optional.of(mapItem(rs)) : Optional.empty();
      }
    }
  }

  private void insertMovement(
      Connection conn, long itemId, int delta, String reason, Instant now, String note)
      throws SQLException {
    try (PreparedStatement ps =
        conn.prepareStatement(
            """
            INSERT INTO stock_movements (item_id, delta, reason, ts_utc, note)
            VALUES (?, ?, ?, ?, ?)
            """)) {
      ps.setLong(1, itemId);
      ps.setInt(2, delta);
      ps.setString(3, reason);
      ps.setString(4, now.toString());
      ps.setString(5, note);
      ps.executeUpdate();
    }
  }

  private static InventoryItem mapItem(ResultSet rs) throws SQLException {
    return new InventoryItem(
        rs.getLong(1),
        rs.getString(2),
        rs.getString(3),
        rs.getLong(4),
        rs.getString(5),
        rs.getLong(6),
        rs.getInt(7),
        rs.getInt(8));
  }
}
