package dev.javaprojects.inventory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.GraphicsEnvironment;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class InventoryManagerTest {
  private static final Clock FIXED_CLOCK =
      Clock.fixed(Instant.parse("2026-06-15T12:00:00Z"), ZoneOffset.UTC);

  @Test
  void enforcesStockOutRollbackValuationDuplicateSkuAndMovementInvariant() {
    try (Database db = Database.openInMemory()) {
      InventoryService service = new InventoryService(db, FIXED_CLOCK);

      InventoryItem mouse =
          service.addItem("PER-01", "Wireless Mouse", "Peripherals", 2499L, 10, 3);
      InventoryItem cable =
          service.addItem("CAB-02", "USB-C Cable", "Electronics", 1250L, 4, 5);

      // Duplicate SKU (case-insensitive) fails cleanly
      assertThrows(
          InventoryException.class,
          () -> service.addItem("per-01", "Another Mouse", "Peripherals", 1000L, 1, 1));

      // Stock in +5 and stock out -7 leaves 8 units
      InventoryItem updated = service.recordMovement(mouse.id(), 5, "Restock", "PO-11");
      assertEquals(15, updated.quantity());
      updated = service.recordMovement(mouse.id(), -7, "Dispatch", "SO-22");
      assertEquals(8, updated.quantity());

      // Stock out beyond available quantity (8 - 9 = -1) throws and rolls back completely
      int movementsBeforeFail = service.movementsForItem(mouse.id()).size();
      assertThrows(
          InventoryException.class,
          () -> service.recordMovement(mouse.id(), -9, "Oversell", "Should rollback"));
      InventoryItem afterFail = service.findById(mouse.id()).orElseThrow();
      assertEquals(8, afterFail.quantity());
      assertEquals(movementsBeforeFail, service.movementsForItem(mouse.id()).size());

      // Invariant: SQL sum of stock_movements equals item quantity for every item
      assertEquals(afterFail.quantity(), service.movementSumForItem(mouse.id()));
      assertEquals(cable.quantity(), service.movementSumForItem(cable.id()));

      // Exact cents valuation: 8 * 2499 + 4 * 1250 = 19992 + 5000 = 24992 ($249.92)
      InventoryService.DashboardStats stats = service.dashboardStats();
      assertEquals(2, stats.totalItems());
      assertEquals(12, stats.totalUnits());
      assertEquals(1, stats.lowStockCount()); // cable qty 4 <= reorder 5
      assertEquals(24992L, stats.totalValuationCents());
    }
  }

  @Test
  void csvImportReportsExactBadLineNumbersAndExportsRoundTrip(@TempDir Path dir) throws Exception {
    Path csvIn = dir.resolve("import.csv");
    Files.writeString(
        csvIn,
        """
        sku,name,category,unit_price,quantity,reorder_level
        SKU-10,"Desk Lamp, LED",Office Supplies,35.50,6,2
        BAD-COLS,Missing fields,Electronics
        SKU-NEG,Negative Price,Hardware,-4.00,5,1
        SKU-QTY,Bad Int,Hardware,12.00,abc,1
        SKU-10,Duplicate SKU Row,Office Supplies,10.00,1,1
        SKU-20,USB Hub,Electronics,19.95,10,3
        """,
        StandardCharsets.UTF_8);

    try (Database db = Database.openInMemory()) {
      InventoryService service = new InventoryService(db, FIXED_CLOCK);
      InventoryService.CsvImportResult result = service.importCsv(csvIn);

      assertEquals(2, result.importedCount());
      assertEquals(4, result.errors().size());
      assertTrue(result.errors().get(0).startsWith("Line 3:"));
      assertTrue(result.errors().get(1).startsWith("Line 4:"));
      assertTrue(result.errors().get(2).startsWith("Line 5:"));
      assertTrue(result.errors().get(3).startsWith("Line 6:"));

      Path csvOut = dir.resolve("exported.csv");
      service.exportCsv(csvOut);
      List<String> outLines = Files.readAllLines(csvOut, StandardCharsets.UTF_8);
      assertEquals(3, outLines.size());
      assertTrue(outLines.get(1).contains("\"Desk Lamp, LED\""));
      assertTrue(outLines.get(2).contains("SKU-20,USB Hub,Electronics,19.95,10,3"));
    }
  }

  @Test
  void uiSmokeTestRendersTableFiltersAndValuationOnEdt() throws Exception {
    Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Requires non-headless display");
    try (Database db = Database.openInMemory()) {
      InventoryService service = new InventoryService(db, FIXED_CLOCK);
      service.addItem("MON-27", "27in Monitor", "Electronics", 29900L, 2, 3);
      service.addItem("PEN-09", "Gel Pen Box", "Office Supplies", 750L, 20, 5);

      SwingUtilities.invokeAndWait(
          () -> {
            InventoryFrame frame = new InventoryFrame(service);
            assertEquals(2, frame.visibleRowCount());
            assertTrue(frame.dashboardSummaryText().contains("$748.00"));
            assertTrue(frame.dashboardSummaryText().contains("Low Stock: 1"));

            frame.setSearchFilter("Monitor");
            assertEquals(1, frame.visibleRowCount());

            frame.setSearchFilter("");
            assertEquals(2, frame.visibleRowCount());
            frame.dispose();
          });
    }
  }
}
