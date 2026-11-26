package dev.javaprojects.inventory;

import java.awt.GraphicsEnvironment;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Locale;
import javax.swing.SwingUtilities;

/** Entry point launching the Swing Inventory Manager UI or running {@code --snapshot}. */
public final class Main {
  private static final System.Logger LOGGER = System.getLogger(Main.class.getName());

  private Main() {}

  /** Launches the Swing UI, or seeds a demo snapshot when {@code --snapshot} is supplied. */
  public static void main(String[] args) {
    boolean snapshot = false;
    Path dbPath = Path.of("inventory.db");

    for (int i = 0; i < args.length; i++) {
      switch (args[i]) {
        case "--snapshot" -> snapshot = true;
        case "--db" -> {
          if (i + 1 >= args.length) {
            System.err.println("Missing file path after --db");
            System.exit(1);
            return;
          }
          dbPath = Path.of(args[++i]);
        }
        case "--help", "-h" -> {
          System.out.println("Usage: inventory [--db inventory.db] [--snapshot]");
          return;
        }
        default -> {
          System.err.println("Unknown option: " + args[i]);
          System.exit(1);
          return;
        }
      }
    }

    if (snapshot) {
      runSnapshot();
      return;
    }

    if (GraphicsEnvironment.isHeadless()) {
      System.err.println("Headless environment detected. Pass --snapshot for CLI verification.");
      System.exit(1);
      return;
    }

    final Database database;
    try {
      database = Database.openFile(dbPath);
    } catch (InventoryException ex) {
      LOGGER.log(System.Logger.Level.ERROR, "Failed opening inventory database", ex);
      System.err.println("Database error: " + ex.getMessage());
      System.exit(1);
      return;
    }

    InventoryService service = new InventoryService(database, Clock.systemUTC());
    SwingUtilities.invokeLater(
        () -> {
          InventoryFrame frame = new InventoryFrame(service);
          frame.addWindowListener(
              new WindowAdapter() {
                @Override
                public void windowClosed(WindowEvent e) {
                  database.close();
                }
              });
          frame.setVisible(true);
        });
  }

  private static void runSnapshot() {
    try (Database db = Database.openInMemory()) {
      InventoryService service = new InventoryService(db, Clock.systemUTC());
      InventoryItem kb =
          service.addItem("SKU-101", "Mechanical Keyboard", "Peripherals", 8950L, 12, 4);
      service.addItem("SKU-205", "USB-C Dock", "Electronics", 14900L, 3, 5);
      service.recordMovement(kb.id(), -2, "Order #410", "Shipped batch");

      InventoryService.DashboardStats stats = service.dashboardStats();
      System.out.printf(
          Locale.ROOT,
          "Inventory Snapshot -> SKUs: %d | Units: %d | Low Stock: %d | Valuation: %s%n",
          stats.totalItems(),
          stats.totalUnits(),
          stats.lowStockCount(),
          new Money(stats.totalValuationCents()).format());
      for (InventoryItem item : service.listItems()) {
        System.out.printf(
            Locale.ROOT,
            " - %-8s | %-20s | qty=%2d | price=%s | val=%s | %s%n",
            item.sku(),
            item.name(),
            item.quantity(),
            new Money(item.unitPriceCents()).format(),
            new Money(item.totalValuationCents()).format(),
            item.isLowStock() ? "LOW" : "OK");
      }
    }
  }
}
