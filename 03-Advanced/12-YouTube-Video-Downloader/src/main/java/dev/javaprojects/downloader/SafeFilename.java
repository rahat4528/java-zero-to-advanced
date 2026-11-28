package dev.javaprojects.downloader;

import java.util.Locale;
import java.util.Set;

/** Sanitizes untrusted server filenames and URL path segments safely for Windows/POSIX disks. */
public final class SafeFilename {
  private static final int MAX_LEN = 180;
  private static final Set<String> RESERVED_WINDOWS =
      Set.of(
          "CON", "PRN", "AUX", "NUL",
          "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
          "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9");

  private SafeFilename() {}

  /** Sanitizes raw filename input against traversal, control bytes, illegal chars, and Windows devices. */
  public static String sanitize(String rawName) {
    if (rawName == null || rawName.isBlank()) {
      return "download.bin";
    }
    String normalized = rawName.replace('\\', '/');
    int lastSlash = normalized.lastIndexOf('/');
    String base = lastSlash >= 0 ? normalized.substring(lastSlash + 1) : normalized;
    base = base.replaceAll("\\.\\.", "_");

    StringBuilder sb = new StringBuilder(base.length());
    for (int i = 0; i < base.length(); i++) {
      char c = base.charAt(i);
      if (c < 0x20 || c == 0x7F || "<>:\"/\\|?*".indexOf(c) >= 0) {
        sb.append('_');
      } else {
        sb.append(c);
      }
    }
    String clean = sb.toString().trim();
    while (clean.endsWith(".") || clean.endsWith(" ")) {
      clean = clean.substring(0, clean.length() - 1);
    }
    if (clean.isEmpty() || ".".equals(clean) || "..".equals(clean)) {
      return "download.bin";
    }
    String stem = clean;
    String ext = "";
    int dot = clean.indexOf('.');
    if (dot > 0) {
      stem = clean.substring(0, dot);
      ext = clean.substring(dot);
    }
    if (RESERVED_WINDOWS.contains(stem.toUpperCase(Locale.ROOT))) {
      clean = "_" + clean;
    }
    if (clean.length() > MAX_LEN) {
      int cut = Math.max(1, MAX_LEN - ext.length());
      clean = clean.substring(0, Math.min(clean.length(), cut)) + ext;
    }
    return clean;
  }
}
