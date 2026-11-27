# 20-File-Explorer-GUI

A Java 21 Swing file explorer built on `java.nio.file`, featuring a lazy-expanded `JTree` folder pane, sortable `JTable` details view (`Name`, `Size`, `Type`, `Modified`), browser-style back/forward/up navigation and clickable breadcrumbs, hidden-files toggle, asynchronous `SwingWorker` copy/move/search with cancellation, collision resolution dialogs (`Replace` / `Keep Both name (2).ext` / `Skip`), and symlink-loop protection.

---

## 1. Overview
**20-File-Explorer-GUI** isolates all filesystem operations (`FileOps`) and directory history tracking (`NavigationHistory`) from Swing tree/table models (`FolderTreeModel`, `FileTableModel`, `SearchTask`) and presentation views (`ExplorerFrame`). Recursive size computation, copy/move trees, and subtree search all track canonical real paths to stop symbolic-link cycles cleanly.

---

## 2. Problem Statement
Naive GUI file managers freeze the Event Dispatch Thread on directory recursion or large file copies, overwrite target files without asking, recurse endlessly on circular symlinks, or embed filesystem manipulation directly inside Swing button listeners where it cannot be unit-tested cleanly.

---

## 3. Objectives
- Render a lazy-loading folder tree (`TreeWillExpandListener` with placeholder children) paired with a sortable `TableRowSorter` file table.
- Execute recursive copy, move, and subtree search off the EDT (`SwingWorker` / `SearchTask`) with progress reporting and prompt cooperative cancellation.
- Prompt users cleanly on target collisions (`Replace`, `Keep Both` generating `"name (2).ext"`, or `Skip`).
- Protect recursive properties and subtree search against symbolic-link loops and report unreadable/permission-denied folders gracefully.

---

## 4. Features
- **Pure NIO Service (`FileOps`)**: Handles listing, recursive delete, validated create/rename (rejecting blanks, `/`, `\`, NUL, `.` and `..`), copy/move with collision callback, recursive properties, and subtree search.
- **Navigation & Breadcrumbs (`NavigationHistory`)**: Maintains back/forward stacks, up-to-parent traversal, clickable path segments, and editable path bar.
- **Lazy Tree & Sortable Details (`FolderTreeModel`, `FileTableModel`)**: Numeric sorting on file size bytes, type labels, and timestamps with hidden-file filtering.
- **Cancellation & Conflict Dialogs (`ExplorerFrame`)**: Cancels in-progress transfers/searches via `AtomicBoolean` and presents tri-state conflict dialogs on the EDT.

---

## 5. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — immutable records (`FileEntry`, `PropertiesSummary`, `TransferProgress`), switch expressions, text blocks.
- **Filesystem & UI**: Pure JDK (`java.nio.file` + `javax.swing`). Zero external runtime dependencies.
- **Packaging & Quality**: `maven-jar-plugin` (`Main-Class` manifest), JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Internet / External Service Required**: No.

---

## 6. Folder Structure
```text
20-File-Explorer-GUI/
├── config/checkstyle.xml
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/java/dev/javaprojects/fileexplorer/
    │   ├── ExplorerException.java
    │   ├── ExplorerFrame.java
    │   ├── FileOps.java
    │   ├── FileTableModel.java
    │   ├── FolderTreeModel.java
    │   ├── Main.java
    │   ├── NavigationHistory.java
    │   └── SearchTask.java
    └── test/java/dev/javaprojects/fileexplorer/
        └── FileExplorerTest.java
```

---

## 7. Prerequisites
- **JDK 21+** (`java` and `javac`)
- Desktop display for the interactive Swing window (`--demo` runs headlessly)

---

## 8. Build and Run

### Windows (PowerShell / CMD)
```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp clean verify -Pquality
java -jar target\file-explorer-gui-1.0.0.jar
java -jar target\file-explorer-gui-1.0.0.jar --demo
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/file-explorer-gui-1.0.0.jar
java -jar target/file-explorer-gui-1.0.0.jar --demo
```

---

## 9. Testing Instructions
```bash
./mvnw -B -ntp clean verify -Pquality
```
JaCoCo line coverage across core non-UI classes is `237/391` (`60.6%`, with `NavigationHistory` at `90.0%`) and `376/737` (`51.0%`) across all non-`Main` classes (2 OS-conditional tests were skipped on Windows: POSIX `chmod 000` permissions and privileged `Files.createSymbolicLink`, alongside simulated canonical-path cycle protection running directly). Tests verify recursive tree copy/move, `"name (2).ext"` collision numbering, invalid rename guards, history navigation, cooperative cancellation mid-copy, and Swing EDT mounting/disposal.

---

## 10. Demo Evidence
Captured from real invocations of `target\file-explorer-gui-1.0.0.jar`:

```text
> java -jar target\file-explorer-gui-1.0.0.jar --demo
Demo Copied=1 DestFiles=2 DestBytes=22 SearchHits=3

> java -jar target\file-explorer-gui-1.0.0.jar --badflag
Error: Unknown option: --badflag
(Exit code: 2)
```

---

## 11. Known Limitations & Environment Notes
- On Windows without Administrator or Developer Mode symlink privilege, `Files.createSymbolicLink` throws a filesystem privilege error; the OS symlink test is guarded with `Assumptions` while canonical cycle termination (`visitedRealDirs`) is verified directly in tests.
- POSIX `chmod` permission-denied test skips cleanly on Windows (`Assumptions.assumeFalse(IS_WINDOWS)`).
- Real human drag/click sequences on `ExplorerFrame` buttons and dialogs are not interactively driven beyond EDT frame setup/disposal smoke verification.

---

## 12. Testing Status
- **Built**: Yes (`maven.compiler.release=21` compiled with `-Xlint:all -Werror`, zero warnings; Checkstyle + SpotBugs `-Pquality` passed with 0 findings).
- **Run**: Yes (`--demo` copy/collision/properties/search showcase + `--badflag` exit code `2`).
- **Tested**: 4 / 6 JUnit 5 tests passed on Windows, 0 failed, 2 OS-specific tests skipped via `Assumptions` (POSIX permission-denied test + unprivileged OS symlink creation test).
- **Unverified**: Interactive multi-click `JFileChooser` / `JOptionPane` dialogs in a live GUI user session, plus POSIX permission-denied behavior on Linux/macOS.
