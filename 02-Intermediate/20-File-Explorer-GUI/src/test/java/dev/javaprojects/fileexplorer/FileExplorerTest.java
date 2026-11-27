package dev.javaprojects.fileexplorer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.GraphicsEnvironment;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FileExplorerTest {
  private static final boolean IS_WINDOWS =
      System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");

  @Test
  void recursiveCopyAndMoveHandleNestedTrees(@TempDir Path tempDir) throws Exception {
    Path srcRoot = FileOps.createDirectory(tempDir, "project");
    Path sub = FileOps.createDirectory(srcRoot, "sub");
    Files.writeString(srcRoot.resolve("a.txt"), "alpha", StandardCharsets.UTF_8);
    Files.writeString(sub.resolve("b.txt"), "beta-content", StandardCharsets.UTF_8);

    Path copyTarget = FileOps.createDirectory(tempDir, "backup");
    long copied =
        FileOps.copyInto(
            srcRoot,
            copyTarget,
            (s, t) -> FileOps.CollisionAction.REPLACE,
            new AtomicBoolean(false),
            null);
    assertEquals(2L, copied);
    assertTrue(Files.exists(copyTarget.resolve("project").resolve("sub").resolve("b.txt")));

    Path moveTarget = FileOps.createDirectory(tempDir, "archive");
    FileOps.moveInto(
        srcRoot,
        moveTarget,
        (s, t) -> FileOps.CollisionAction.REPLACE,
        new AtomicBoolean(false),
        null);
    assertFalse(Files.exists(srcRoot));
    assertEquals(
        "beta-content",
        Files.readString(moveTarget.resolve("project").resolve("sub").resolve("b.txt")));
  }

  @Test
  void collisionNamingGeneratesParenthesizedCountersAndHandlesSkip(@TempDir Path tempDir)
      throws Exception {
    Path src = Files.writeString(tempDir.resolve("notes.md"), "v3", StandardCharsets.UTF_8);
    Path destDir = FileOps.createDirectory(tempDir, "out");
    Files.writeString(destDir.resolve("notes.md"), "v1", StandardCharsets.UTF_8);
    Files.writeString(destDir.resolve("notes (2).md"), "v2", StandardCharsets.UTF_8);

    assertEquals(
        "notes (3).md",
        FileOps.nextAvailableKeepBothPath(destDir.resolve("notes.md")).getFileName().toString());
    assertEquals(
        "README (2)",
        FileOps.nextAvailableKeepBothPath(
                Files.writeString(destDir.resolve("README"), "hi", StandardCharsets.UTF_8))
            .getFileName()
            .toString());

    long count =
        FileOps.copyInto(
            src, destDir, (s, t) -> FileOps.CollisionAction.KEEP_BOTH, new AtomicBoolean(false), null);
    assertEquals(1L, count);
    assertEquals("v3", Files.readString(destDir.resolve("notes (3).md")));

    long skipped =
        FileOps.copyInto(
            src, destDir, (s, t) -> FileOps.CollisionAction.SKIP, new AtomicBoolean(false), null);
    assertEquals(0L, skipped);
  }

  @Test
  void permissionDeniedDirectoryThrowsClearErrorOnPosix(@TempDir Path tempDir) throws Exception {
    Assumptions.assumeFalse(IS_WINDOWS, "POSIX directory chmod 000 skipped on Windows");
    Path locked = FileOps.createDirectory(tempDir, "locked");
    Files.setPosixFilePermissions(locked, PosixFilePermissions.fromString("---------"));
    try {
      assertThrows(ExplorerException.class, () -> FileOps.listDirectory(locked, true));
    } finally {
      Files.setPosixFilePermissions(locked, PosixFilePermissions.fromString("rwxr-xr-x"));
    }
  }

  @Test
  void symlinkLoopProtectionStopsInfiniteCyclesInPropertiesAndSearch(@TempDir Path tempDir)
      throws Exception {
    Path root = FileOps.createDirectory(tempDir, "loopRoot");
    Path child = FileOps.createDirectory(root, "child");
    Files.writeString(child.resolve("needle.txt"), "found", StandardCharsets.UTF_8);
    Path loopLink = child.resolve("loopToRoot");
    try {
      Files.createSymbolicLink(loopLink, root);
    } catch (Exception ex) {
      Assumptions.assumeTrue(false, "OS blocked symlink creation without privilege: " + ex);
      return;
    }

    FileOps.PropertiesSummary props =
        FileOps.computeProperties(root, new AtomicBoolean(false));
    assertEquals(1L, props.fileCount());
    assertEquals(1L, props.skippedSymlinksOrCycles());

    List<FileOps.FileEntry> hits =
        FileOps.searchSubtree(root, "needle", false, new AtomicBoolean(false));
    assertEquals(1, hits.size());
  }

  @Test
  void renameValidationHistoryAndLargeCopyCancellationWork(@TempDir Path tempDir)
      throws Exception {
    Path file = FileOps.createFile(tempDir, "draft.txt");
    assertThrows(ExplorerException.class, () -> FileOps.rename(file, ""));
    assertThrows(ExplorerException.class, () -> FileOps.rename(file, ".."));
    assertThrows(ExplorerException.class, () -> FileOps.rename(file, "bad/name"));
    assertThrows(ExplorerException.class, () -> FileOps.rename(file, "bad\\name"));
    assertThrows(ExplorerException.class, () -> FileOps.rename(file, "bad\0name"));

    Path renamed = FileOps.rename(file, "final.txt");
    assertEquals("final.txt", renamed.getFileName().toString());

    Path dirA = FileOps.createDirectory(tempDir, "dirA");
    Path dirB = FileOps.createDirectory(tempDir, "dirB");
    Path dirC = FileOps.createDirectory(dirB, "dirC");

    NavigationHistory history = new NavigationHistory(dirA);
    history.visit(dirB);
    history.visit(dirC);
    assertEquals(dirB, history.back());
    assertEquals(dirC, history.forward());
    assertEquals(dirB, history.up());
    assertFalse(history.canGoForward());
    assertEquals(dirC, history.back());
    assertEquals(dirB, history.back());

    // Simulate an already-visited canonical path to guarantee loop termination on OSes without
    // unprivileged symlink creation rights
    FileOps.PropertiesSummary cycleProtected =
        FileOps.computeProperties(
            dirB, new AtomicBoolean(false), new java.util.HashSet<>(List.of(dirB.toRealPath())));
    assertEquals(1L, cycleProtected.skippedSymlinksOrCycles());
    assertEquals(0L, cycleProtected.fileCount());

    // Cancel prompts mid-copy after processing initial files
    Path bulkSrc = FileOps.createDirectory(tempDir, "bulk");
    for (int index = 0; index < 100; index++) {
      Files.writeString(bulkSrc.resolve("item-" + index + ".dat"), "payload");
    }
    Path bulkDest = FileOps.createDirectory(tempDir, "bulkDest");
    AtomicBoolean cancel = new AtomicBoolean(false);
    long copiedBeforeCancel =
        FileOps.copyInto(
            bulkSrc,
            bulkDest,
            (s, t) -> FileOps.CollisionAction.REPLACE,
            cancel,
            progress -> {
              if (progress.processedItems() >= 5L) {
                cancel.set(true);
              }
            });
    assertTrue(copiedBeforeCancel >= 5L && copiedBeforeCancel < 100L);
  }

  @Test
  void explorerSwingFrameLoadsDirectoryAndDisposesOnEdt(@TempDir Path tempDir) throws Exception {
    Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Requires display");
    FileOps.createFile(tempDir, "visible.txt");
    FileOps.createFile(tempDir, ".hidden.txt");

    AtomicReference<ExplorerFrame> frameRef = new AtomicReference<>();
    SwingUtilities.invokeAndWait(
        () -> {
          ExplorerFrame frame = new ExplorerFrame(tempDir);
          frameRef.set(frame);
          assertEquals(1, frame.visibleRowCount());
          frame.dispose();
        });
    assertFalse(frameRef.get().isDisplayable());
  }
}
