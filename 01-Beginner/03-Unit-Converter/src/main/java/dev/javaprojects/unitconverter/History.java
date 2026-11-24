package dev.javaprojects.unitconverter;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Objects;

/** Bounded conversion history keeping up to {@value #MAX_SIZE} most recent entries. */
public final class History {
  /** Maximum number of retained conversion records. */
  public static final int MAX_SIZE = 10;

  private final Deque<ConversionRecord> entries = new ArrayDeque<>(MAX_SIZE);

  /** Records a conversion at the front of the history, evicting the oldest if full. */
  public void record(ConversionRecord item) {
    Objects.requireNonNull(item, "item must not be null");
    if (entries.size() == MAX_SIZE) {
      entries.removeLast();
    }
    entries.addFirst(item);
  }

  /** Returns an immutable snapshot of stored records ordered newest-first. */
  public List<ConversionRecord> entries() {
    return List.copyOf(entries);
  }

  /** Returns the current number of stored records. */
  public int size() {
    return entries.size();
  }

  /** Removes all recorded conversions. */
  public void clear() {
    entries.clear();
  }
}
