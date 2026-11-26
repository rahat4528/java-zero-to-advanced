package dev.javaprojects.zipper;

import java.io.PrintStream;
import java.util.Locale;
import java.util.Objects;

/** Callback interface receiving archive byte-processing progress updates. */
@FunctionalInterface
public interface ProgressReporter {
  /** Reports progress for {@code entryName} out of {@code totalBytes}. */
  void onProgress(String entryName, long processedBytes, long totalBytes);

  /** Returns a no-op progress reporter useful in non-interactive tests. */
  static ProgressReporter noop() {
    return (entryName, processedBytes, totalBytes) -> {};
  }

  /** Returns a terminal progress-bar reporter printing updates onto {@code out}. */
  static ProgressReporter console(PrintStream out) {
    Objects.requireNonNull(out, "out must not be null");
    return new ProgressReporter() {
      private int lastPercent = -1;

      @Override
      public void onProgress(String entryName, long processedBytes, long totalBytes) {
        int percent =
            totalBytes <= 0
                ? 100
                : (int) Math.min(100L, Math.round((processedBytes * 100.0) / totalBytes));
        if (percent == lastPercent && percent < 100) {
          return;
        }
        lastPercent = percent;
        int filled = percent / 5;
        String bar = "=".repeat(filled) + " ".repeat(20 - filled);
        out.printf(Locale.ROOT, "\r[%s] %3d%% (%s)", bar, percent, entryName);
        if (percent >= 100) {
          out.println();
        }
        out.flush();
      }
    };
  }
}
