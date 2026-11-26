package dev.javaprojects.zipper;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.Objects;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

/** Lists, verifies (CRC + stream integrity), and safely extracts ZIP archives. */
public final class ArchiveReader {
  private static final int BUFFER_SIZE = 8192;

  private ArchiveReader() {}

  /** Summary returned after testing an archive's entries and CRC checksums. */
  public record IntegrityReport(int entryCount, long verifiedBytes) {}

  /** Lists entry metadata from {@code archive}. */
  public static List<ArchiveEntryInfo> list(Path archive) throws IOException {
    requireArchiveExists(archive);
    List<ArchiveEntryInfo> entries = new ArrayList<>();
    try (ZipFile zipFile = new ZipFile(archive.toFile(), StandardCharsets.UTF_8)) {
      Enumeration<? extends ZipEntry> e = zipFile.entries();
      while (e.hasMoreElements()) {
        ZipEntry entry = e.nextElement();
        FileTime ft = entry.getLastModifiedTime();
        Instant modified = ft != null ? ft.toInstant() : null;
        entries.add(
            new ArchiveEntryInfo(
                entry.getName(),
                entry.isDirectory(),
                entry.getSize(),
                entry.getCompressedSize(),
                modified,
                entry.getCrc()));
      }
    } catch (ZipException ex) {
      throw new ZipperException("Corrupt or invalid ZIP archive: " + ex.getMessage(), ex);
    }
    return entries;
  }

  /**
   * Reads every byte of every entry in {@code archive} so CRC-32 and deflated stream errors surface
   * reliably.
   */
  public static IntegrityReport test(Path archive, ProgressReporter reporter) throws IOException {
    requireArchiveExists(archive);
    final ProgressReporter effectiveReporter =
        reporter == null ? ProgressReporter.noop() : reporter;
    long totalEstimated = Files.size(archive);
    int entryCount = 0;
    long verifiedBytes = 0L;

    try (ZipFile zipFile = new ZipFile(archive.toFile(), StandardCharsets.UTF_8)) {
      Enumeration<? extends ZipEntry> e = zipFile.entries();
      byte[] buffer = new byte[BUFFER_SIZE];
      while (e.hasMoreElements()) {
        ZipEntry entry = e.nextElement();
        entryCount++;
        if (!entry.isDirectory()) {
          CRC32 crc = new CRC32();
          try (InputStream in = zipFile.getInputStream(entry)) {
            int read;
            while ((read = in.read(buffer)) != -1) {
              crc.update(buffer, 0, read);
              verifiedBytes += read;
            }
          }
          long expectedCrc = entry.getCrc();
          if (expectedCrc >= 0 && crc.getValue() != expectedCrc) {
            throw new ZipperException(
                "CRC mismatch for entry "
                    + entry.getName()
                    + " (expected="
                    + Long.toHexString(expectedCrc)
                    + ", actual="
                    + Long.toHexString(crc.getValue())
                    + ")");
          }
          effectiveReporter.onProgress(
              entry.getName(), Math.min(verifiedBytes, Math.max(totalEstimated, verifiedBytes)),
              Math.max(totalEstimated, verifiedBytes));
        }
      }
    } catch (ZipException ex) {
      throw new ZipperException("CRC or ZIP integrity failure: " + ex.getMessage(), ex);
    }

    if (entryCount > 0) {
      effectiveReporter.onProgress("verified", 1L, 1L);
    }
    return new IntegrityReport(entryCount, verifiedBytes);
  }

  /**
   * Safely extracts {@code archive} into {@code targetDir}, enforcing Zip-Slip protection, UTF-8
   * names, mtime preservation, and overwrite refusal unless {@code force} is {@code true}.
   */
  public static int extract(
      Path archive, Path targetDir, boolean force, ProgressReporter reporter) throws IOException {
    requireArchiveExists(archive);
    Objects.requireNonNull(targetDir, "targetDir must not be null");
    final ProgressReporter effectiveReporter =
        reporter == null ? ProgressReporter.noop() : reporter;

    Files.createDirectories(targetDir);
    Path normalizedRoot = targetDir.toAbsolutePath().normalize();
    long totalUncompressed = computeTotalDeclaredSize(archive);
    int extracted = 0;
    long writtenBytes = 0L;

    try (ZipInputStream zis =
        new ZipInputStream(
            new BufferedInputStream(Files.newInputStream(archive)), StandardCharsets.UTF_8)) {
      byte[] buffer = new byte[BUFFER_SIZE];
      ZipEntry entry;
      while ((entry = zis.getNextEntry()) != null) {
        String name = entry.getName();
        Path target = PathSanitizer.resolveSafeTarget(normalizedRoot, name);
        if (entry.isDirectory()) {
          if (Files.exists(target) && !Files.isDirectory(target)) {
            throw new ZipperException("Cannot extract directory over existing file: " + target);
          }
          Files.createDirectories(target);
        } else {
          Path parent = target.getParent();
          if (parent != null) {
            Files.createDirectories(parent);
          }
          if (Files.isDirectory(target)) {
            throw new ZipperException("Cannot overwrite directory with file: " + target);
          }
          if (Files.exists(target) && !force) {
            throw new ZipperException(
                "Destination file exists (use --force to overwrite): " + target);
          }
          try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(target))) {
            int read;
            while ((read = zis.read(buffer)) != -1) {
              out.write(buffer, 0, read);
              writtenBytes += read;
              effectiveReporter.onProgress(name, writtenBytes, totalUncompressed);
            }
          }
        }
        FileTime mtime = entry.getLastModifiedTime();
        if (mtime != null && Files.exists(target)) {
          Files.setLastModifiedTime(target, mtime);
        }
        zis.closeEntry();
        extracted++;
      }
      if (totalUncompressed == 0L && extracted > 0) {
        effectiveReporter.onProgress("done", 1L, 1L);
      }
    } catch (ZipException ex) {
      throw new ZipperException("ZIP extraction failure: " + ex.getMessage(), ex);
    }
    return extracted;
  }

  private static long computeTotalDeclaredSize(Path archive) throws IOException {
    long total = 0L;
    try (ZipFile zipFile = new ZipFile(archive.toFile(), StandardCharsets.UTF_8)) {
      Enumeration<? extends ZipEntry> e = zipFile.entries();
      while (e.hasMoreElements()) {
        ZipEntry entry = e.nextElement();
        long s = entry.getSize();
        if (s > 0) {
          total += s;
        }
      }
    } catch (ZipException ex) {
      throw new ZipperException("Corrupt or invalid ZIP archive: " + ex.getMessage(), ex);
    }
    return total;
  }

  private static void requireArchiveExists(Path archive) {
    Objects.requireNonNull(archive, "archive must not be null");
    if (!Files.exists(archive) || Files.isDirectory(archive)) {
      throw new ZipperException("Archive file does not exist: " + archive);
    }
  }
}
