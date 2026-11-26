package dev.javaprojects.zipper;

import java.nio.file.Path;
import java.util.Objects;

/** Path normalization and Zip-Slip guard utilities for ZIP entry names. */
public final class PathSanitizer {
  private PathSanitizer() {}

  /** Converts a relative local path into a forward-slash ZIP entry name. */
  public static String toZipEntryName(Path relativePath, boolean directory) {
    Objects.requireNonNull(relativePath, "relativePath must not be null");
    String raw = relativePath.toString().replace('\\', '/');
    while (raw.startsWith("/")) {
      raw = raw.substring(1);
    }
    if (raw.isEmpty() || ".".equals(raw)) {
      throw new ZipperException("Refusing empty archive entry path");
    }
    if (directory && !raw.endsWith("/")) {
      return raw + "/";
    }
    if (!directory && raw.endsWith("/")) {
      return raw.substring(0, raw.length() - 1);
    }
    return raw;
  }

  /**
   * Validates a ZIP entry name against traversal attacks ({@code ..}, leading slashes, Windows
   * drive letters, NUL bytes) and resolves it strictly under {@code targetRoot}.
   */
  public static Path resolveSafeTarget(Path targetRoot, String entryName) {
    Objects.requireNonNull(targetRoot, "targetRoot must not be null");
    if (entryName == null || entryName.isEmpty()) {
      throw new ZipperException("Unsafe ZIP entry: empty entry name");
    }
    if (entryName.indexOf('\0') >= 0) {
      throw new ZipperException("Unsafe ZIP entry containing NUL byte: " + entryName);
    }
    if (entryName.startsWith("/") || entryName.startsWith("\\")) {
      throw new ZipperException("Unsafe absolute ZIP entry path: " + entryName);
    }
    if (hasWindowsDrivePrefix(entryName)) {
      throw new ZipperException("Unsafe drive-letter ZIP entry path: " + entryName);
    }

    String forward = entryName.replace('\\', '/');
    if (forward.startsWith("/")) {
      throw new ZipperException("Unsafe absolute ZIP entry path: " + entryName);
    }
    String trimmed = forward.endsWith("/") ? forward.substring(0, forward.length() - 1) : forward;
    if (trimmed.isEmpty()) {
      throw new ZipperException("Unsafe ZIP entry path: " + entryName);
    }
    String[] segments = trimmed.split("/", -1);
    for (String seg : segments) {
      if (seg.isEmpty() || ".".equals(seg) || "..".equals(seg)) {
        throw new ZipperException("Unsafe ZIP entry segment in path: " + entryName);
      }
      if (hasWindowsDrivePrefix(seg)) {
        throw new ZipperException("Unsafe drive-letter segment in ZIP entry: " + entryName);
      }
    }

    Path normalizedRoot = targetRoot.toAbsolutePath().normalize();
    Path resolved = normalizedRoot.resolve(trimmed).normalize();
    if (!resolved.startsWith(normalizedRoot) || resolved.equals(normalizedRoot)) {
      throw new ZipperException("Zip-Slip attack blocked for entry: " + entryName);
    }
    return resolved;
  }

  private static boolean hasWindowsDrivePrefix(String text) {
    return text.length() >= 2 && Character.isLetter(text.charAt(0)) && text.charAt(1) == ':';
  }
}
