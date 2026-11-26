package dev.javaprojects.zipper;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Creates UTF-8 ZIP archives preserving directory hierarchy, empty directories, modified times,
 * configurable compression level ({@code 0..9}), and overwrite guards.
 */
public final class ArchiveWriter {
  private static final int BUFFER_SIZE = 8192;

  private ArchiveWriter() {}

  private record PendingEntry(
      Path sourcePath, String entryName, boolean directory, BasicFileAttributes attrs) {}

  /** Writes {@code inputs} into {@code outputZip} and returns the count of written entries. */
  public static int create(
      Path outputZip, List<Path> inputs, int level, boolean force, ProgressReporter reporter)
      throws IOException {
    Objects.requireNonNull(outputZip, "outputZip must not be null");
    Objects.requireNonNull(inputs, "inputs must not be null");
    final ProgressReporter effectiveReporter =
        reporter == null ? ProgressReporter.noop() : reporter;

    if (level < 0 || level > 9) {
      throw new ZipperException("Compression level must be 0..9, got " + level);
    }
    if (inputs.isEmpty()) {
      throw new ZipperException("At least one input file or directory is required");
    }
    if (Files.exists(outputZip) && !force) {
      throw new ZipperException(
          "Output archive already exists (use --force to overwrite): " + outputZip);
    }
    for (Path input : inputs) {
      if (!Files.exists(input)) {
        throw new ZipperException("Input path does not exist: " + input);
      }
    }

    final List<PendingEntry> pending = collectEntries(inputs);
    long totalBytes = 0L;
    for (PendingEntry item : pending) {
      if (!item.directory()) {
        totalBytes += item.attrs().size();
      }
    }

    Path normalizedOut = outputZip.toAbsolutePath().normalize();
    Path parent = normalizedOut.getParent();
    if (parent != null) {
      Files.createDirectories(parent);
    }

    Path tempZip =
        Files.createTempFile(
            parent != null ? parent : Path.of("."), "zipper-", ".tmp");
    boolean success = false;
    try {
      long processed = 0L;
      try (ZipOutputStream zos =
          new ZipOutputStream(
              new BufferedOutputStream(Files.newOutputStream(tempZip)),
              StandardCharsets.UTF_8)) {
        zos.setLevel(level);
        byte[] buffer = new byte[BUFFER_SIZE];
        for (PendingEntry item : pending) {
          ZipEntry zipEntry = new ZipEntry(item.entryName());
          zipEntry.setLastModifiedTime(item.attrs().lastModifiedTime());
          zos.putNextEntry(zipEntry);
          if (!item.directory()) {
            try (InputStream in =
                new BufferedInputStream(Files.newInputStream(item.sourcePath()))) {
              int read;
              while ((read = in.read(buffer)) != -1) {
                zos.write(buffer, 0, read);
                processed += read;
                effectiveReporter.onProgress(item.entryName(), processed, totalBytes);
              }
            }
          }
          zos.closeEntry();
        }
        if (totalBytes == 0L && !pending.isEmpty()) {
          effectiveReporter.onProgress(pending.get(pending.size() - 1).entryName(), 0L, 0L);
        }
      }
      if (force) {
        Files.move(
            tempZip,
            normalizedOut,
            StandardCopyOption.REPLACE_EXISTING);
      } else {
        if (Files.exists(normalizedOut)) {
          throw new ZipperException(
              "Output archive already exists (use --force to overwrite): " + outputZip);
        }
        Files.move(tempZip, normalizedOut);
      }
      success = true;
      return pending.size();
    } finally {
      if (!success) {
        Files.deleteIfExists(tempZip);
      }
    }
  }

  private static List<PendingEntry> collectEntries(List<Path> inputs) throws IOException {
    List<PendingEntry> entries = new ArrayList<>();
    Set<String> seenNames = new HashSet<>();

    for (Path rawInput : inputs) {
      Path absInput = rawInput.toAbsolutePath().normalize();
      Path baseParent = absInput.getParent();
      if (Files.isDirectory(absInput)) {
        Path rootForRelative = baseParent != null ? baseParent : absInput;
        Files.walkFileTree(
            absInput,
            new SimpleFileVisitor<>() {
              @Override
              public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                Path rel = rootForRelative.relativize(dir);
                String name = PathSanitizer.toZipEntryName(rel, true);
                if (seenNames.add(name)) {
                  entries.add(new PendingEntry(dir, name, true, attrs));
                }
                return FileVisitResult.CONTINUE;
              }

              @Override
              public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                Path rel = rootForRelative.relativize(file);
                String name = PathSanitizer.toZipEntryName(rel, false);
                if (seenNames.add(name)) {
                  entries.add(new PendingEntry(file, name, false, attrs));
                }
                return FileVisitResult.CONTINUE;
              }
            });
      } else {
        BasicFileAttributes attrs = Files.readAttributes(absInput, BasicFileAttributes.class);
        Path fileName = absInput.getFileName();
        if (fileName == null) {
          throw new ZipperException("Cannot resolve file name for input: " + rawInput);
        }
        String name = PathSanitizer.toZipEntryName(fileName, false);
        if (seenNames.add(name)) {
          entries.add(new PendingEntry(absInput, name, false, attrs));
        }
      }
    }
    return entries;
  }
}
