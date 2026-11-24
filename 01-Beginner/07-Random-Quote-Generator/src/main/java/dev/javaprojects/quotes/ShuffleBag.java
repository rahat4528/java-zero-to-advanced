package dev.javaprojects.quotes;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Random;

/**
 * Shuffle-bag selector guaranteeing every item appears exactly once per cycle before reshuffling.
 *
 * @param <T> element type held in the bag
 */
public final class ShuffleBag<T> {
  private final List<T> masterItems;
  private final Random random;
  private final List<T> remaining = new ArrayList<>();

  /** Creates a shuffle bag over {@code items} driven by the injected {@link Random}. */
  public ShuffleBag(List<T> items, Random random) {
    Objects.requireNonNull(items, "items must not be null");
    this.random = Objects.requireNonNull(random, "random must not be null");
    if (items.isEmpty()) {
      throw new QuoteException("Cannot create shuffle bag from empty collection");
    }
    this.masterItems = List.copyOf(items);
    refill();
  }

  /** Draws the next item, reshuffling a fresh cycle once all items have been emitted. */
  public T next() {
    if (remaining.isEmpty()) {
      refill();
    }
    return remaining.remove(remaining.size() - 1);
  }

  /** Returns the number of items left in the current cycle. */
  public int remainingInCycle() {
    return remaining.size();
  }

  /** Returns the total number of distinct items managed by this bag. */
  public int size() {
    return masterItems.size();
  }

  private void refill() {
    remaining.clear();
    remaining.addAll(masterItems);
    Collections.shuffle(remaining, random);
  }
}
