package dev.javaprojects.fileexplorer;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Pure {@link java.nio.file} service supporting directory listing, recursive copy/move with
 * collision policies and cancellation, validation-safe rename, delete, recursive properties with
 * symlink-loop protection, and subtree search.
 */
public final class FileOps {
  /** Action applied when copying or moving onto an existing target file. */
  public enum CollisionAction {
    REPLACE,
    KEEP_BOTH,
    SKIP
  }

  /** Interactive or scripted callback choosing what to do when {@code target} already exists. */
  @FunctionalInterface
  public interface CollisionResolver {
    /** Decides how to handle collision for {@code source} -> {@code target}. */
    CollisionAction resolve(Path source, Path target);
  }

  /** Immutable metadata row displayed in the details table and tree view. */
  public record FileEntry(
      Path path,
      String name,
      boolean directory,
      boolean symbolicLink,
      boolean hidden,
      long sizeBytes,
      String typeLabel,
      Instant modifiedAt) {}

  /** Recursive properties summary computed safely with cycle detection. */
  public record PropertiesSummary(
      Path path,
      long totalBytes,
      long fileCount,
      long directoryCount,
      long skippedSymlinksOrCycles,
      long unreadableEntries,
      String permissionsText,
      Instant modifiedAt) {}

  /** Progress snapshot published during asynchronous copy/move operations. */
  public record TransferProgress(long processedItems, String currentItem, boolean cancelled) {}

  private FileOps() {}

  /** Lists direct children of {@code dir}, throwing a clean error when unreadable/missing. */
  public static List<FileEntry> listDirectory(Path dir, boolean includeHidden) {
    Objects.requireNonNull(dir, "dir");
    if (!Files.isDirectory(dir)) {
      throw new ExplorerException("Not a directory: " + dir);
    }
    final List<FileEntry> entries = new ArrayList<>();
    try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
      for (Path child : stream) {
        if (!includeHidden && isHiddenSafe(child)) {
          continue;
        }
        entries.add(readEntry(child));
      }
    } catch (AccessDeniedException ex) {
      throw new ExplorerException("Permission denied opening directory: " + dir, ex);
    } catch (IOException ex) {
      throw new ExplorerException("Failed reading directory " + dir + ": " + ex.getMessage(), ex);
    }
    entries.sort(
        Comparator.comparing(FileEntry::directory)
            .reversed()
            .thenComparing(e -> e.name().toLowerCase(Locale.ROOT)));
    return List.copyOf(entries);
  }

  /** Reads lightweight file/directory metadata without traversing symlinks. */
  public static FileEntry readEntry(Path path) {
    try {
      BasicFileAttributes attrs =
          Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
      boolean isDir = attrs.isDirectory();
      boolean isLink = attrs.isSymbolicLink();
      String name = path.getFileName() == null ? path.toString() : path.getFileName().toString();
      String type = resolveTypeLabel(name, isDir, isLink);
      long size = isDir ? 0L : attrs.size();
      return new FileEntry(
          path,
          name,
          isDir,
          isLink,
          isHiddenSafe(path),
          size,
          type,
          attrs.lastModifiedTime().toInstant());
    } catch (IOException ex) {
      String name = path.getFileName() == null ? path.toString() : path.getFileName().toString();
      return new FileEntry(
          path, name, Files.isDirectory(path), false, false, 0L, "File", Instant.EPOCH);
    }
  }

  /** Creates a new directory under {@code parent} after strict filename validation. */
  public static Path createDirectory(Path parent, String name) {
    validateSingleName(name);
    Path target = parent.resolve(name.trim());
    if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
      throw new ExplorerException("Target already exists: " + target.getFileName());
    }
    try {
      return Files.createDirectory(target);
    } catch (IOException ex) {
      throw new ExplorerException("Failed creating folder '" + name + "': " + ex.getMessage(), ex);
    }
  }

  /** Creates a new empty file under {@code parent} after strict filename validation. */
  public static Path createFile(Path parent, String name) {
    validateSingleName(name);
    Path target = parent.resolve(name.trim());
    if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
      throw new ExplorerException("Target already exists: " + target.getFileName());
    }
    try {
      return Files.createFile(target);
    } catch (IOException ex) {
      throw new ExplorerException("Failed creating file '" + name + "': " + ex.getMessage(), ex);
    }
  }

  /** Validates {@code newName} and renames {@code target} within its parent folder cleanly. */
  public static Path rename(Path target, String newName) {
    Objects.requireNonNull(target, "target");
    validateSingleName(newName);
    if (!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
      throw new ExplorerException("Source does not exist: " + target);
    }
    Path destination = target.resolveSibling(newName.trim());
    if (!destination.equals(target) && Files.exists(destination, LinkOption.NOFOLLOW_LINKS)) {
      throw new ExplorerException("Destination already exists: " + newName);
    }
    try {
      return Files.move(target, destination);
    } catch (IOException ex) {
      throw new ExplorerException("Failed renaming to '" + newName + "': " + ex.getMessage(), ex);
    }
  }

  /** Recursively deletes a file, symlink, or directory tree cleanly. */
  public static void deleteRecursive(Path target) {
    Objects.requireNonNull(target, "target");
    if (!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
      throw new ExplorerException("Path does not exist: " + target);
    }
    try {
      if (Files.isSymbolicLink(target) || !Files.isDirectory(target, LinkOption.NOFOLLOW_LINKS)) {
        Files.delete(target);
        return;
      }
      Files.walkFileTree(
          target,
          new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs)
                throws IOException {
              Files.delete(file);
              return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException exc)
                throws IOException {
              if (exc != null) {
                throw exc;
              }
              Files.delete(dir);
              return FileVisitResult.CONTINUE;
            }
          });
    } catch (IOException ex) {
      throw new ExplorerException("Failed deleting '" + target + "': " + ex.getMessage(), ex);
    }
  }

  /**
   * Copies {@code source} (file or recursive tree) into {@code destDir}, handling name collisions,
   * reporting progress, and halting promptly when {@code cancelled} flips {@code true}.
   */
  public static long copyInto(
      Path source,
      Path destDir,
      CollisionResolver resolver,
      AtomicBoolean cancelled,
      Consumer<TransferProgress> progressListener) {
    Objects.requireNonNull(source, "source");
    Objects.requireNonNull(destDir, "destDir");
    Objects.requireNonNull(resolver, "resolver");
    Objects.requireNonNull(cancelled, "cancelled");
    if (!Files.exists(source, LinkOption.NOFOLLOW_LINKS)) {
      throw new ExplorerException("Source does not exist: " + source);
    }
    Path normalizedSource = source.toAbsolutePath().normalize();
    Path targetRoot = destDir.toAbsolutePath().normalize().resolve(normalizedSource.getFileName());
    if (normalizedSource.equals(destDir.toAbsolutePath().normalize())
        || targetRoot.startsWith(normalizedSource + java.io.File.separator)) {
      throw new ExplorerException("Cannot copy a folder into itself");
    }

    long copied = 0L;
    if (!Files.isDirectory(normalizedSource, LinkOption.NOFOLLOW_LINKS)) {
      Path finalDest = resolveDestinationFile(normalizedSource, targetRoot, resolver);
      if (finalDest != null && !cancelled.get()) {
        copySingleFile(normalizedSource, finalDest);
        copied = 1L;
        publish(progressListener, copied, finalDest.toString(), false);
      }
      return copied;
    }

    final Set<Path> visitedDirs = new HashSet<>();
    final long[] counter = {0L};

    try {
      Files.walkFileTree(
          normalizedSource,
          new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs)
                throws IOException {
              if (cancelled.get()) {
                publish(progressListener, counter[0], dir.toString(), true);
                return FileVisitResult.TERMINATE;
              }
              Path realDir = dir.toRealPath();
              if (!visitedDirs.add(realDir)) {
                return FileVisitResult.SKIP_SUBTREE;
              }
              Path rel = normalizedSource.relativize(dir);
              Path destSub = targetRoot.resolve(rel);
              Files.createDirectories(destSub);
              return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs)
                throws IOException {
              if (cancelled.get()) {
                publish(progressListener, counter[0], file.toString(), true);
                return FileVisitResult.TERMINATE;
              }
              Path rel = normalizedSource.relativize(file);
              Path rawDest = targetRoot.resolve(rel);
              Path resolvedDest = resolveDestinationFile(file, rawDest, resolver);
              if (resolvedDest != null) {
                copySingleFile(file, resolvedDest);
                counter[0]++;
                publish(progressListener, counter[0], resolvedDest.toString(), false);
              }
              return FileVisitResult.CONTINUE;
            }
          });
      return counter[0];
    } catch (IOException ex) {
      throw new ExplorerException("Copy failed: " + ex.getMessage(), ex);
    }
  }

  /**
   * Moves {@code source} into {@code destDir}, copying + deleting cleanly across filesystems and
   * respecting collision policies and cancellation.
   */
  public static Path moveInto(
      Path source,
      Path destDir,
      CollisionResolver resolver,
      AtomicBoolean cancelled,
      Consumer<TransferProgress> progressListener) {
    Objects.requireNonNull(source, "source");
    Objects.requireNonNull(destDir, "destDir");
    Objects.requireNonNull(resolver, "resolver");
    Objects.requireNonNull(cancelled, "cancelled");
    if (cancelled.get()) {
      return null;
    }
    Path candidateTarget = destDir.toAbsolutePath().normalize().resolve(source.getFileName());
    if (!Files.isDirectory(source, LinkOption.NOFOLLOW_LINKS)) {
      Path finalTarget = resolveDestinationFile(source, candidateTarget, resolver);
      if (finalTarget == null || cancelled.get()) {
        return null;
      }
      try {
        Files.move(source, finalTarget, StandardCopyOption.REPLACE_EXISTING);
        publish(progressListener, 1L, finalTarget.toString(), false);
        return finalTarget;
      } catch (IOException ex) {
        copySingleFile(source, finalTarget);
        try {
          Files.delete(source);
        } catch (IOException delEx) {
          throw new ExplorerException("Failed deleting source after move: " + delEx.getMessage(),
              delEx);
        }
        publish(progressListener, 1L, finalTarget.toString(), false);
        return finalTarget;
      }
    }

    copyInto(source, destDir, resolver, cancelled, progressListener);
    if (!cancelled.get()) {
      deleteRecursive(source);
      return candidateTarget;
    }
    return null;
  }

  /**
   * Computes non-existing sibling name following `"name (2).ext"`, `"name (3).ext"` collision
   * numbering cleanly.
   */
  public static Path nextAvailableKeepBothPath(Path desiredPath) {
    Objects.requireNonNull(desiredPath, "desiredPath");
    if (!Files.exists(desiredPath, LinkOption.NOFOLLOW_LINKS)) {
      return desiredPath;
    }
    String fileName =
        desiredPath.getFileName() == null ? "file" : desiredPath.getFileName().toString();
    int dot = fileName.lastIndexOf('.');
    String stem = dot > 0 ? fileName.substring(0, dot) : fileName;
    String ext = dot > 0 ? fileName.substring(dot) : "";
    int suffix = 2;
    while (true) {
      Path candidate = desiredPath.resolveSibling(stem + " (" + suffix + ")" + ext);
      if (!Files.exists(candidate, LinkOption.NOFOLLOW_LINKS)) {
        return candidate;
      }
      suffix++;
    }
  }

  /** Computes recursive size/counts/permissions safely without traversing symbolic-link cycles. */
  public static PropertiesSummary computeProperties(Path target, AtomicBoolean cancelled) {
    return computeProperties(target, cancelled, new HashSet<>());
  }

  static PropertiesSummary computeProperties(
      Path target, AtomicBoolean cancelled, Set<Path> visitedRealDirs) {
    Objects.requireNonNull(target, "target");
    Objects.requireNonNull(cancelled, "cancelled");
    Objects.requireNonNull(visitedRealDirs, "visitedRealDirs");
    if (!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
      throw new ExplorerException("Path not found: " + target);
    }

    final long[] metrics = new long[5]; // bytes, files, dirs, symlinks/cycles, unreadable
    final Instant[] modified = {Instant.EPOCH};
    try {
      BasicFileAttributes rootAttrs =
          Files.readAttributes(target, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
      modified[0] = rootAttrs.lastModifiedTime().toInstant();

      if (!rootAttrs.isDirectory() || rootAttrs.isSymbolicLink()) {
        metrics[0] = rootAttrs.size();
        metrics[rootAttrs.isSymbolicLink() ? 3 : 1] = 1L;
      } else {
        Files.walkFileTree(
            target,
            new SimpleFileVisitor<>() {
              @Override
              public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                if (cancelled.get()) {
                  return FileVisitResult.TERMINATE;
                }
                if (attrs.isSymbolicLink()) {
                  metrics[3]++;
                  return FileVisitResult.SKIP_SUBTREE;
                }
                try {
                  Path real = dir.toRealPath();
                  if (!visitedRealDirs.add(real)) {
                    metrics[3]++;
                    return FileVisitResult.SKIP_SUBTREE;
                  }
                } catch (IOException ex) {
                  metrics[4]++;
                  return FileVisitResult.SKIP_SUBTREE;
                }
                metrics[2]++;
                return FileVisitResult.CONTINUE;
              }

              @Override
              public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                if (cancelled.get()) {
                  return FileVisitResult.TERMINATE;
                }
                if (attrs.isSymbolicLink()) {
                  metrics[3]++;
                } else {
                  metrics[1]++;
                  metrics[0] += attrs.size();
                }
                return FileVisitResult.CONTINUE;
              }

              @Override
              public FileVisitResult visitFileFailed(Path file, IOException exc) {
                metrics[4]++;
                return FileVisitResult.CONTINUE;
              }
            });
      }
    } catch (IOException ex) {
      throw new ExplorerException("Failed reading properties for " + target, ex);
    }

    return new PropertiesSummary(
        target,
        metrics[0],
        metrics[1],
        metrics[2],
        metrics[3],
        metrics[4],
        readPermissionsText(target),
        modified[0]);
  }

  /**
   * Searches subtree case-insensitively with symlink-loop protection and prompt cancellation
   * support cleanly.
   */
  public static List<FileEntry> searchSubtree(
      Path root, String query, boolean includeHidden, AtomicBoolean cancelled) {
    Objects.requireNonNull(root, "root");
    Objects.requireNonNull(cancelled, "cancelled");
    if (!Files.isDirectory(root)) {
      throw new ExplorerException("Search root is not a directory: " + root);
    }
    String needle = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
    if (needle.isEmpty()) {
      return List.of();
    }
    final List<FileEntry> matches = new ArrayList<>();
    final Set<Path> visitedRealDirs = new HashSet<>();
    try {
      Files.walkFileTree(
          root,
          new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
              if (cancelled.get()) {
                return FileVisitResult.TERMINATE;
              }
              if (attrs.isSymbolicLink()) {
                return FileVisitResult.SKIP_SUBTREE;
              }
              try {
                Path real = dir.toRealPath();
                if (!visitedRealDirs.add(real)) {
                  return FileVisitResult.SKIP_SUBTREE;
                }
              } catch (IOException ex) {
                return FileVisitResult.SKIP_SUBTREE;
              }
              if (!dir.equals(root)) {
                if (!includeHidden && isHiddenSafe(dir)) {
                  return FileVisitResult.SKIP_SUBTREE;
                }
                String name = dir.getFileName() == null ? "" : dir.getFileName().toString();
                if (name.toLowerCase(Locale.ROOT).contains(needle)) {
                  matches.add(readEntry(dir));
                }
              }
              return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
              if (cancelled.get()) {
                return FileVisitResult.TERMINATE;
              }
              if (!includeHidden && isHiddenSafe(file)) {
                return FileVisitResult.CONTINUE;
              }
              String name = file.getFileName() == null ? "" : file.getFileName().toString();
              if (name.toLowerCase(Locale.ROOT).contains(needle)) {
                matches.add(readEntry(file));
              }
              return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException exc) {
              return FileVisitResult.CONTINUE;
            }
          });
    } catch (IOException ex) {
      throw new ExplorerException("Search failed in " + root + ": " + ex.getMessage(), ex);
    }
    return List.copyOf(matches);
  }

  /** Rejects empty names, path separators, NUL bytes, and relative {@code .}/{@code ..}. */
  public static void validateSingleName(String rawName) {
    if (rawName == null || rawName.isBlank()) {
      throw new ExplorerException("File or folder name must not be blank");
    }
    String trimmed = rawName.trim();
    if (".".equals(trimmed) || "..".equals(trimmed)) {
      throw new ExplorerException("Invalid relative name: " + trimmed);
    }
    if (trimmed.indexOf('/') >= 0
        || trimmed.indexOf('\\') >= 0
        || trimmed.indexOf('\0') >= 0) {
      throw new ExplorerException("Name cannot contain path separators or NUL: " + trimmed);
    }
  }

  private static Path resolveDestinationFile(
      Path source, Path candidate, CollisionResolver resolver) {
    if (!Files.exists(candidate, LinkOption.NOFOLLOW_LINKS)) {
      return candidate;
    }
    CollisionAction action = resolver.resolve(source, candidate);
    return switch (action) {
      case REPLACE -> candidate;
      case KEEP_BOTH -> nextAvailableKeepBothPath(candidate);
      case SKIP -> null;
    };
  }

  private static void copySingleFile(Path source, Path dest) {
    try {
      Path parent = dest.getParent();
      if (parent != null) {
        Files.createDirectories(parent);
      }
      Files.copy(
          source, dest, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
    } catch (IOException ex) {
      throw new ExplorerException(
          "Failed copying '" + source.getFileName() + "': " + ex.getMessage(), ex);
    }
  }

  private static boolean isHiddenSafe(Path path) {
    try {
      String name = path.getFileName() == null ? "" : path.getFileName().toString();
      return name.startsWith(".") || Files.isHidden(path);
    } catch (IOException ex) {
      return false;
    }
  }

  private static String readPermissionsText(Path target) {
    try {
      PosixFileAttributes posix =
          Files.readAttributes(target, PosixFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
      return PosixFilePermissions.toString(posix.permissions());
    } catch (UnsupportedOperationException | IOException ignored) {
      return (Files.isReadable(target) ? "r" : "-")
          + (Files.isWritable(target) ? "w" : "-")
          + (Files.isExecutable(target) ? "x" : "-");
    }
  }

  private static String resolveTypeLabel(String name, boolean isDir, boolean isLink) {
    if (isLink) {
      return "Symlink";
    }
    if (isDir) {
      return "Folder";
    }
    int dot = name.lastIndexOf('.');
    return dot > 0 && dot < name.length() - 1
        ? name.substring(dot + 1).toUpperCase(Locale.ROOT) + " File"
        : "File";
  }

  private static void publish(
      Consumer<TransferProgress> listener, long count, String current, boolean cancelled) {
    if (listener != null) {
      listener.accept(new TransferProgress(count, current, cancelled));
    }
  }
}
