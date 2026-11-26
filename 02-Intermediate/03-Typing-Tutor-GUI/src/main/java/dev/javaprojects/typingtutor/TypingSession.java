package dev.javaprojects.typingtutor;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Pure interactive typing session state machine tracking cursor position, keystroke accuracy,
 * pause-adjusted WPM via an injected {@link Clock}, backspace mode, and completion star rating.
 */
public final class TypingSession {
  /** Visual rendering state per lesson character. */
  public enum CharState {
    CORRECT,
    WRONG,
    CURRENT,
    PENDING
  }

  /** Session lifecycle states. */
  public enum State {
    READY,
    RUNNING,
    PAUSED,
    COMPLETED
  }

  private final Lesson lesson;
  private final Clock clock;
  private boolean allowBackspace;

  private State state = State.READY;
  private int cursor;
  private final boolean[] wrongPositions;
  private int totalKeystrokes;
  private int errorKeystrokes;

  private Instant startedAt;
  private Instant pausedAt;
  private long pausedNanos;
  private long completedActiveNanos;

  /** Creates a new session for {@code lesson} using monotonic/injectable {@code clock}. */
  public TypingSession(Lesson lesson, Clock clock, boolean allowBackspace) {
    this.lesson = Objects.requireNonNull(lesson, "lesson must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.allowBackspace = allowBackspace;
    this.wrongPositions = new boolean[lesson.text().length()];
  }

  /** Feeds a typed character; starts the session automatically on first keystroke. */
  public void typeChar(char ch) {
    if (state == State.PAUSED || state == State.COMPLETED) {
      return;
    }
    Instant now = clock.instant();
    if (state == State.READY) {
      startedAt = now;
      state = State.RUNNING;
    }
    totalKeystrokes++;
    char expected = lesson.text().charAt(cursor);
    boolean match = ch == expected;
    wrongPositions[cursor] = !match;
    if (!match) {
      errorKeystrokes++;
    }
    cursor++;
    if (cursor >= lesson.text().length()) {
      completedActiveNanos = computeActiveNanos(now);
      state = State.COMPLETED;
    }
  }

  /** Deletes the preceding typed character when backspace is enabled and session is running. */
  public void backspace() {
    if (!allowBackspace || state != State.RUNNING || cursor <= 0) {
      return;
    }
    cursor--;
    wrongPositions[cursor] = false;
  }

  /** Pauses active time accumulation if currently running. */
  public void pause() {
    if (state != State.RUNNING) {
      return;
    }
    pausedAt = clock.instant();
    state = State.PAUSED;
  }

  /** Resumes typing after a pause, subtracting paused duration cleanly from elapsed time. */
  public void resume() {
    if (state != State.PAUSED) {
      return;
    }
    long pausedSpan = Math.max(0L, Duration.between(pausedAt, clock.instant()).toNanos());
    pausedNanos += pausedSpan;
    pausedAt = null;
    state = State.RUNNING;
  }

  /** Toggles whether backspace edits are permitted. */
  public void setAllowBackspace(boolean allowBackspace) {
    this.allowBackspace = allowBackspace;
  }

  /** Returns {@code true} if backspace is enabled. */
  public boolean isAllowBackspace() {
    return allowBackspace;
  }

  /** Returns the target lesson. */
  public Lesson lesson() {
    return lesson;
  }

  /** Returns current session lifecycle state. */
  public State state() {
    return state;
  }

  /** Returns the index of the next character expected (`0..text.length()`). */
  public int cursor() {
    return cursor;
  }

  /** Returns total recorded typing keystrokes (excluding backspace). */
  public int totalKeystrokes() {
    return totalKeystrokes;
  }

  /** Returns total erroneous keystrokes recorded across the session. */
  public int errorKeystrokes() {
    return errorKeystrokes;
  }

  /** Computes current keystroke accuracy percentage (0.0–100.0, defaulting to 100.0). */
  public double accuracy() {
    if (totalKeystrokes == 0) {
      return 100.0;
    }
    int correct = totalKeystrokes - errorKeystrokes;
    double raw = (correct * 100.0) / totalKeystrokes;
    return BigDecimal.valueOf(raw).setScale(1, RoundingMode.HALF_UP).doubleValue();
  }

  /** Computes WPM = (typed characters / 5) / active minutes (0.0 when no time elapsed). */
  public double wpm() {
    long activeNanos =
        state == State.COMPLETED ? completedActiveNanos : computeActiveNanos(clock.instant());
    if (activeNanos <= 0L || cursor == 0) {
      return 0.0;
    }
    double minutes = activeNanos / 60_000_000_000.0;
    double raw = (cursor / 5.0) / minutes;
    return BigDecimal.valueOf(raw).setScale(1, RoundingMode.HALF_UP).doubleValue();
  }

  /**
   * Returns 0 stars if incomplete; 3 stars if {@code accuracy >= 95%} and {@code wpm >= targetWpm};
   * 2 stars if {@code accuracy >= 85%} and {@code wpm >= 75% * targetWpm}; else 1 star.
   */
  public int stars() {
    if (state != State.COMPLETED) {
      return 0;
    }
    double acc = accuracy();
    double currentWpm = wpm();
    int target = lesson.targetWpm();
    if (acc >= 95.0 && currentWpm >= target) {
      return 3;
    }
    if (acc >= 85.0 && currentWpm >= target * 0.75) {
      return 2;
    }
    return 1;
  }

  /** Returns character rendering states matching each character index in the lesson text. */
  public List<CharState> charStates() {
    int len = lesson.text().length();
    List<CharState> result = new ArrayList<>(len);
    for (int i = 0; i < len; i++) {
      if (i < cursor) {
        result.add(wrongPositions[i] ? CharState.WRONG : CharState.CORRECT);
      } else if (i == cursor && state != State.COMPLETED) {
        result.add(CharState.CURRENT);
      } else {
        result.add(CharState.PENDING);
      }
    }
    return List.copyOf(result);
  }

  private long computeActiveNanos(Instant now) {
    if (startedAt == null) {
      return 0L;
    }
    Instant effectiveNow = state == State.PAUSED && pausedAt != null ? pausedAt : now;
    long gross = Math.max(0L, Duration.between(startedAt, effectiveNow).toNanos());
    return Math.max(0L, gross - pausedNanos);
  }
}
