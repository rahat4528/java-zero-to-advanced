package dev.javaprojects.musicplayer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.random.RandomGenerator;

/**
 * Pure playback order state machine supporting sequential, shuffle-bag (no repeats until every
 * track has played), repeat modes ({@code OFF}, {@code ALL}, {@code ONE}), and index updates on
 * track removal or drag-reordering.
 */
public final class PlaybackQueue {
  /** Loop repetition behavior at track/playlist boundaries. */
  public enum RepeatMode {
    OFF,
    ALL,
    ONE
  }

  private final RandomGenerator random;
  private final List<Integer> history = new ArrayList<>();
  private final List<Integer> shuffleRemaining = new ArrayList<>();

  private int trackCount;
  private int currentIndex = -1;
  private boolean shuffle;
  private RepeatMode repeatMode = RepeatMode.OFF;

  /** Constructs a playback queue controller driven by an injectable {@link RandomGenerator}. */
  public PlaybackQueue(RandomGenerator random) {
    this.random = Objects.requireNonNull(random, "random");
  }

  /** Resets queue state to match a freshly loaded playlist of {@code newCount} items. */
  public void setTrackCount(int newCount, int initialIndex) {
    if (newCount < 0) {
      throw new MusicException("trackCount cannot be negative: " + newCount);
    }
    this.trackCount = newCount;
    this.history.clear();
    this.shuffleRemaining.clear();
    if (newCount == 0) {
      this.currentIndex = -1;
      return;
    }
    this.currentIndex =
        initialIndex >= 0 && initialIndex < newCount ? initialIndex : 0;
    refillShuffleBag(this.currentIndex);
  }

  /** Updates repeat behavior (`OFF`, `ALL`, or `ONE`). */
  public void setRepeatMode(RepeatMode mode) {
    this.repeatMode = Objects.requireNonNull(mode, "mode");
  }

  /** Enables or disables no-repeat shuffle playback cleanly. */
  public void setShuffle(boolean enabled) {
    this.shuffle = enabled;
    refillShuffleBag(currentIndex);
  }

  /** Selects an explicit index directly and resets shuffle cycle cleanly around it. */
  public void select(int index) {
    if (trackCount == 0 || index < 0 || index >= trackCount) {
      throw new MusicException("Track index out of range: " + index);
    }
    if (currentIndex >= 0 && currentIndex != index) {
      history.add(currentIndex);
    }
    currentIndex = index;
    if (shuffle) {
      shuffleRemaining.remove(Integer.valueOf(index));
      if (shuffleRemaining.isEmpty()) {
        refillShuffleBag(index);
      }
    }
  }

  /** Computes and advances to the next track index according to active shuffle & repeat modes. */
  public OptionalInt next(boolean trackEndedNaturally) {
    if (trackCount == 0) {
      currentIndex = -1;
      return OptionalInt.empty();
    }
    if (currentIndex < 0) {
      currentIndex = 0;
      refillShuffleBag(0);
      return OptionalInt.of(0);
    }
    if (trackEndedNaturally && repeatMode == RepeatMode.ONE) {
      return OptionalInt.of(currentIndex);
    }
    if (repeatMode == RepeatMode.ONE && !trackEndedNaturally) {
      return OptionalInt.of(currentIndex);
    }

    if (shuffle) {
      if (shuffleRemaining.isEmpty()) {
        if (repeatMode == RepeatMode.ALL) {
          refillShuffleBag(trackCount > 1 ? currentIndex : -1);
        } else {
          return OptionalInt.empty();
        }
      }
      if (shuffleRemaining.isEmpty()) {
        return OptionalInt.empty();
      }
      history.add(currentIndex);
      currentIndex = shuffleRemaining.remove(0);
      return OptionalInt.of(currentIndex);
    }

    if (currentIndex + 1 < trackCount) {
      history.add(currentIndex);
      currentIndex++;
      return OptionalInt.of(currentIndex);
    }
    if (repeatMode == RepeatMode.ALL) {
      history.add(currentIndex);
      currentIndex = 0;
      return OptionalInt.of(0);
    }
    return OptionalInt.empty();
  }

  /** Steps back to prior played track (when shuffled/navigated) or wraps per repeat mode. */
  public OptionalInt previous() {
    if (trackCount == 0) {
      currentIndex = -1;
      return OptionalInt.empty();
    }
    while (!history.isEmpty()) {
      int prev = history.remove(history.size() - 1);
      if (prev >= 0 && prev < trackCount) {
        currentIndex = prev;
        return OptionalInt.of(currentIndex);
      }
    }
    if (currentIndex > 0) {
      currentIndex--;
      return OptionalInt.of(currentIndex);
    }
    if (repeatMode == RepeatMode.ALL || repeatMode == RepeatMode.ONE) {
      currentIndex = trackCount - 1;
      return OptionalInt.of(currentIndex);
    }
    return OptionalInt.of(0);
  }

  /**
   * Adjusts active index, history, and shuffle bag after removing item at {@code removedIndex}.
   *
   * @return {@code true} if the currently playing track itself was removed
   */
  public boolean onTrackRemoved(int removedIndex) {
    if (removedIndex < 0 || removedIndex >= trackCount) {
      throw new MusicException("Invalid track index to remove: " + removedIndex);
    }
    boolean removedCurrent = removedIndex == currentIndex;
    trackCount--;

    shuffleRemaining.remove(Integer.valueOf(removedIndex));
    for (int pos = 0; pos < shuffleRemaining.size(); pos++) {
      int val = shuffleRemaining.get(pos);
      if (val > removedIndex) {
        shuffleRemaining.set(pos, val - 1);
      }
    }
    history.removeIf(item -> item == removedIndex);
    for (int pos = 0; pos < history.size(); pos++) {
      int val = history.get(pos);
      if (val > removedIndex) {
        history.set(pos, val - 1);
      }
    }

    if (trackCount == 0) {
      currentIndex = -1;
      return removedCurrent;
    }
    if (removedCurrent) {
      if (currentIndex >= trackCount) {
        currentIndex = repeatMode == RepeatMode.ALL ? 0 : trackCount - 1;
      }
    } else if (removedIndex < currentIndex) {
      currentIndex--;
    }
    return removedCurrent;
  }

  /** Adjusts active pointer when dragging a track from {@code fromIndex} to {@code toIndex}. */
  public void onTrackMoved(int fromIndex, int toIndex) {
    if (fromIndex < 0 || fromIndex >= trackCount || toIndex < 0 || toIndex >= trackCount) {
      throw new MusicException("Move indices out of bounds");
    }
    if (fromIndex == toIndex) {
      return;
    }
    if (currentIndex == fromIndex) {
      currentIndex = toIndex;
    } else if (fromIndex < currentIndex && toIndex >= currentIndex) {
      currentIndex--;
    } else if (fromIndex > currentIndex && toIndex <= currentIndex) {
      currentIndex++;
    }
    history.clear();
    if (shuffle) {
      refillShuffleBag(currentIndex);
    }
  }

  /** Updates total count cleanly when new tracks are appended without interrupting playback. */
  public void onTracksAppended(int addedCount) {
    if (addedCount <= 0) {
      return;
    }
    int oldCount = trackCount;
    trackCount += addedCount;
    for (int idx = oldCount; idx < trackCount; idx++) {
      shuffleRemaining.add(idx);
    }
    if (currentIndex < 0 && trackCount > 0) {
      currentIndex = 0;
      shuffleRemaining.remove(Integer.valueOf(0));
    }
    shuffleIndices(shuffleRemaining, random);
  }

  private void refillShuffleBag(int excludeIndex) {
    shuffleRemaining.clear();
    for (int idx = 0; idx < trackCount; idx++) {
      if (idx != excludeIndex) {
        shuffleRemaining.add(idx);
      }
    }
    shuffleIndices(shuffleRemaining, random);
  }

  private static void shuffleIndices(List<Integer> list, RandomGenerator rng) {
    for (int idx = list.size() - 1; idx > 0; idx--) {
      int swap = rng.nextInt(idx + 1);
      Collections.swap(list, idx, swap);
    }
  }

  /** Returns active 0-based track index or {@code -1} when playlist is empty. */
  public int currentIndex() {
    return currentIndex;
  }

  /** Returns whether shuffle mode is enabled. */
  public boolean isShuffle() {
    return shuffle;
  }

  /** Returns active repeat mode. */
  public RepeatMode repeatMode() {
    return repeatMode;
  }

  /** Returns number of tracks tracked by the queue. */
  public int trackCount() {
    return trackCount;
  }
}
