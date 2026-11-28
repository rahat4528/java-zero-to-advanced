package dev.javaprojects.cloudstorage;

import java.nio.file.Path;
import java.util.Objects;

/** Enforces safe logical object paths and physical root containment against traversal. */
public final class QuotaAndPathGuard {
  private QuotaAndPathGuard() {}

  /** Normalizes a logical cloud path and rejects traversal, NULs, backslashes, or drive prefixes. */
  public static String normalizeVirtualPath(String rawPath) {
    Objects.requireNonNull(rawPath, "path");
    String trimmed = rawPath.trim();
    if (trimmed.isEmpty() || trimmed.indexOf('\0') >= 0 || trimmed.contains("\\")) {
      throw new CloudException(400, "Invalid cloud path: " + rawPath);
    }
    if (trimmed.contains(":")) {
      throw new CloudException(400, "Drive letters/colons are prohibited in cloud paths.");
    }
    String stripped = trimmed;
    while (stripped.startsWith("/")) {
      stripped = stripped.substring(1);
    }
    while (stripped.endsWith("/")) {
      stripped = stripped.substring(0, stripped.length() - 1);
    }
    if (stripped.isEmpty()) {
      throw new CloudException(400, "Cloud file path cannot be empty.");
    }
    String[] segments = stripped.split("/");
    for (String seg : segments) {
      if (seg.isEmpty() || ".".equals(seg) || "..".equals(seg)) {
        throw new CloudException(400, "Path traversal or empty segment rejected: " + rawPath);
      }
      for (int i = 0; i < seg.length(); i++) {
        char c = seg.charAt(i);
        if (c < 0x20 || c == 0x7F) {
          throw new CloudException(400, "Control characters rejected in cloud path.");
        }
      }
    }
    return String.join("/", segments);
  }

  /** Safely resolves a relative storage key strictly beneath {@code storageRoot}. */
  public static Path resolveUnderRoot(Path storageRoot, String relative) {
    Objects.requireNonNull(storageRoot, "storageRoot");
    Objects.requireNonNull(relative, "relative");
    Path base = storageRoot.toAbsolutePath().normalize();
    Path resolved = base.resolve(relative).normalize();
    if (!resolved.startsWith(base) || resolved.equals(base)) {
      throw new CloudException(400, "Storage root escape rejected.");
    }
    return resolved;
  }
}
