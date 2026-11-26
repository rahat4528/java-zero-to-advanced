package dev.javaprojects.imagefilter;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Parses comma-separated filter pipeline specifications (e.g. {@code
 * "grayscale,blur:2,sharpen"}) and executes them sequentially or in row-parallel mode with timing.
 */
public final class PipelineParser {
  private PipelineParser() {}

  /** Parsed filter stage combining its readable token and executable filter. */
  public record Stage(String spec, Filter filter) {}

  /** Output bundle returned after running a filter pipeline on an input raster. */
  public record PipelineResult(Raster output, List<String> stageSpecs, long elapsedMillis) {
    /** Copies stage labels defensively. */
    public PipelineResult {
      stageSpecs = List.copyOf(stageSpecs);
    }
  }

  /** Parses a comma-separated filter expression into ordered {@link Stage} instances. */
  public static List<Stage> parse(String expression) {
    if (expression == null || expression.isBlank()) {
      throw new FilterException("Filter pipeline must not be empty");
    }
    String[] tokens = expression.split(",");
    List<Stage> stages = new ArrayList<>();
    for (String token : tokens) {
      String clean = token.trim();
      if (clean.isEmpty()) {
        throw new FilterException("Empty stage in pipeline expression: " + expression);
      }
      int colon = clean.indexOf(':');
      String name = colon >= 0 ? clean.substring(0, colon) : clean;
      String param = colon >= 0 ? clean.substring(colon + 1) : null;
      if (param != null && param.isBlank()) {
        throw new FilterException("Missing parameter after ':' in stage: " + clean);
      }
      Filter filter = Filters.resolve(name, param);
      stages.add(new Stage(clean, filter));
    }
    return List.copyOf(stages);
  }

  /** Applies every stage of {@code expression} in order and measures elapsed milliseconds. */
  public static PipelineResult execute(Raster input, String expression, boolean parallel) {
    Objects.requireNonNull(input, "input must not be null");
    List<Stage> stages = parse(expression);
    long startNs = System.nanoTime();
    Raster current = input;
    List<String> labels = new ArrayList<>(stages.size());
    for (Stage s : stages) {
      current = s.filter().apply(current, parallel);
      labels.add(s.spec());
    }
    long elapsedMs = Math.max(0L, (System.nanoTime() - startNs) / 1_000_000L);
    return new PipelineResult(current, labels, elapsedMs);
  }
}
