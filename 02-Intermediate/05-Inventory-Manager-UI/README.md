# 05-Inventory-Manager-UI

A Java 21 Swing + SQLite desktop inventory management application featuring `AbstractTableModel` + `TableRowSorter` filtering, low-stock row highlighting, atomic single-transaction stock movements, cents-based valuation, movement audits, and RFC-4180 CSV import/export.

---

## 1. Overview
**05-Inventory-Manager-UI** separates relational SQLite persistence (`Database`, `InventoryService`) from a responsive Swing workbench (`InventoryFrame`, `ItemTableModel`). Every stock adjustment (`+` stock-in / `-` stock-out) updates `items.quantity` and records an entry inside `stock_movements` within a single database transaction so inventory balances cannot diverge or go negative.

---

## 2. Problem Statement
Spreadsheet-based inventory trackers allow accidental negative quantities, race updates between item totals and audit history logs, lose precision through floating-point currency math, and fail abruptly on malformed CSV rows.

---

## 3. Objectives
- Maintain normalized SQLite tables (`categories`, `items`, `stock_movements`) with foreign-key cascading deletes, `PRAGMA user_version` migrations, and SQL `CHECK(quantity >= 0)` guards.
- Enforce atomic commit/rollback transactions when inserting items or posting stock-in/stock-out adjustments.
- Provide live search, category filtering, low-stock highlighting, exact cents valuation (`Money`), per-item movement history, and line-numbered CSV import validation.
- Keep `InventoryService` and domain records completely free of `javax.swing` dependencies.

---

## 4. Features
- **Sortable & Filterable `JTable`**: `ItemTableModel` paired with `TableRowSorter`, search bar, category dropdown, and low-stock-only filter.
- **Dashboard Summary & Low-Stock Highlight**: Displays SKU count, total units, low-stock count, and total inventory valuation while highlighting rows where `quantity <= reorder_level`.
- **Transactional Stock In / Out & Audit Log**: Prevents stock-out beyond available stock, rolls back cleanly, and lets users inspect chronological `StockMovement` history per item.
- **CSV Import / Export (`CsvCodec`)**: Preserves quoted strings/commas and reports exact 1-based line numbers for invalid or duplicate CSV rows.

---

## 5. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — immutable records (`Category`, `InventoryItem`, `StockMovement`, `Money`), switch expressions, text blocks.
- **UI**: JDK Swing (`javax.swing.JTable`, `AbstractTableModel`, `TableRowSorter`, `DefaultTableCellRenderer`).
- **Database**: SQLite (`org.xerial:sqlite-jdbc:3.54.1.0`) — required by spec for relational schema, transactions, and audit history.
- **Packaging & Quality**: `maven-shade-plugin` (`3.6.2`), JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Internet / External Service Required**: No.

---

## 6. Folder Structure
```text
05-Inventory-Manager-UI/
├── config/checkstyle.xml
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/java/dev/javaprojects/inventory/
    │   ├── Category.java
    │   ├── CsvCodec.java
    │   ├── Database.java
    │   ├── InventoryException.java
    │   ├── InventoryFrame.java
    │   ├── InventoryItem.java
    │   ├── InventoryService.java
    │   ├── ItemTableModel.java
    │   ├── Main.java
    │   ├── Money.java
    │   └── StockMovement.java
    └── test/java/dev/javaprojects/inventory/
        └── InventoryManagerTest.java
```

---

## 7. Prerequisites
- **JDK 21+** (`java` and `javac`)
- Desktop display (`GraphicsEnvironment.isHeadless() == false`) to open the Swing GUI (`--snapshot` supports headless CLI verification)

---

## 8. Build and Run

### Windows (PowerShell / CMD)
```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp clean verify -Pquality
java -jar target\inventory-manager-ui-1.0.0.jar
java -jar target\inventory-manager-ui-1.0.0.jar --snapshot
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/inventory-manager-ui-1.0.0.jar
java -jar target/inventory-manager-ui-1.0.0.jar --snapshot
```

---

## 9. Testing Instructions
```bash
./mvnw -B -ntp clean verify -Pquality
```
JaCoCo line coverage across core domain/service/database classes is `347/454` lines (`76.4%`; `488/789`, `61.9%` across all non-`Main` classes including modal Swing dialogs). Tests verify rollback on over-withdrawal, exact valuation, duplicate SKU rejection, 1-based line-numbered CSV import errors, movement-sum-equals-quantity invariant, and an EDT `InventoryFrame` smoke test.

---

## 10. Demo Evidence
Captured from real invocations of `target\inventory-manager-ui-1.0.0.jar`:

```text
> java -jar target\inventory-manager-ui-1.0.0.jar --snapshot
Inventory Snapshot -> SKUs: 2 | Units: 13 | Low Stock: 1 | Valuation: $1342.00
 - SKU-101  | Mechanical Keyboard  | qty=10 | price=$89.50 | val=$895.00 | OK
 - SKU-205  | USB-C Dock           | qty= 3 | price=$149.00 | val=$447.00 | LOW

> java -jar target\inventory-manager-ui-1.0.0.jar --help
Usage: inventory [--db inventory.db] [--snapshot]

> java -jar target\inventory-manager-ui-1.0.0.jar --bogus
Unknown option: --bogus
(Exit code: 1)
```

---

## 11. Known Limitations
- Passing `--enable-native-access=ALL-UNNAMED` suppresses the JDK 22+ native library notice from `sqlite-jdbc`.
- Interactive dialog flows (`Add Item`, `Edit Item`, `Stock In/Out`, `JFileChooser`) are exercised visually or through direct `InventoryService` calls rather than automated modal robot clicks.

---

## 12. Testing Status
- **Built**: Yes (`maven.compiler.release=21` compiled with `JBR-25.0.2`, `-Xlint:all -Werror`, zero warnings; Checkstyle + SpotBugs `-Pquality` passed with 0 findings).
- **Run**: Yes (`--snapshot`, `--help`, `--bogus` CLI check, and Swing EDT `InventoryFrame` table/filter/valuation smoke test).
- **Tested**: 3 / 3 JUnit 5 tests passed (0 failed, 0 skipped).
- **Unverified**: Manual button/modal dialog clicks inside a live desktop session beyond the EDT smoke test.
