package dev.javaprojects.voicecommand;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * Schedules countdown timers asynchronously using named virtual/daemon threads without blocking
 * the command loop, and exposes an injectable {@link DelayScheduler} for deterministic tests.
 */
public final class TimerService implements AutoCloseable {
  /** Abstraction allowing tests to run scheduled timer callbacks without real-time waiting. */
  @FunctionalInterface
  public interface DelayScheduler {
    /** Schedules {@code task} after {@code minutes} minutes cleanly. */
    void scheduleAfterMinutes(int minutes, Runnable task);
  }

  /** Metadata describing a scheduled timer request. */
  public record ScheduledTimer(long id, int minutes, Instant endsAt) {}

  private final Clock clock;
  private final DelayScheduler scheduler;
  private final ScheduledExecutorService ownedExecutor;
  private final AtomicLong idSequence = new AtomicLong(1L);
  private final CopyOnWriteArrayList<ScheduledTimer> scheduled = new CopyOnWriteArrayList<>();

  /** Constructs a timer service backed by a dedicated named single-thread daemon scheduler. */
  public TimerService(Clock clock) {
    this.clock = Objects.requireNonNull(clock, "clock");
    this.ownedExecutor =
        Executors.newSingleThreadScheduledExecutor(
            runnable -> {
              Thread thread = new Thread(runnable, "voice-timer-worker");
              thread.setDaemon(true);
              return thread;
            });
    this.scheduler =
        (minutes, task) -> ownedExecutor.schedule(task, minutes, TimeUnit.MINUTES);
  }

  /** Constructs a timer service with a custom non-blocking scheduler (used in unit tests). */
  public TimerService(Clock clock, DelayScheduler scheduler) {
    this.clock = Objects.requireNonNull(clock, "clock");
    this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
    this.ownedExecutor = null;
  }

  /** Schedules a timer for {@code minutes} minutes and invokes {@code onComplete} when ready. */
  public ScheduledTimer startTimer(int minutes, Consumer<ScheduledTimer> onComplete) {
    if (minutes <= 0) {
      throw new VoiceException("Timer duration must be positive minutes: " + minutes);
    }
    Objects.requireNonNull(onComplete, "onComplete");
    long id = idSequence.getAndIncrement();
    Instant end = clock.instant().plusSeconds(minutes * 60L);
    ScheduledTimer timer = new ScheduledTimer(id, minutes, end);
    scheduled.add(timer);
    scheduler.scheduleAfterMinutes(minutes, () -> onComplete.accept(timer));
    return timer;
  }

  /** Returns an immutable snapshot of timers created during this session. */
  public List<ScheduledTimer> history() {
    return List.copyOf(new ArrayList<>(scheduled));
  }

  @Override
  public void close() {
    if (ownedExecutor != null) {
      ownedExecutor.shutdownNow();
      try {
        ownedExecutor.awaitTermination(1, TimeUnit.SECONDS);
      } catch (InterruptedException ex) {
        Thread.currentThread().interrupt();
      }
    }
  }
}
