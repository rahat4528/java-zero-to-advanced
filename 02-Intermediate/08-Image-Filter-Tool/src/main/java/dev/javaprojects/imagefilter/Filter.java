package dev.javaprojects.imagefilter;

import java.util.stream.IntStream;

/** Contract implemented by hand-written pixel filters operating on ARGB {@link Raster} buffers. */
@FunctionalInterface
public interface Filter {
  /** Applies this filter to {@code input}, optionally processing rows in parallel. */
  Raster apply(Raster input, boolean parallel);

  /** Helper executing row-based transform either sequentially or via parallel {@code IntStream}. */
  static void forEachRow(int height, boolean parallel, RowConsumer consumer) {
    IntStream range = IntStream.range(0, height);
    if (parallel) {
      range.parallel().forEach(consumer::accept);
    } else {
      range.forEach(consumer::accept);
    }
  }

  /** Functional callback accepting row index {@code y}. */
  @FunctionalInterface
  interface RowConsumer {
    /** Processes all pixels in row {@code y}. */
    void accept(int y);
  }
}
