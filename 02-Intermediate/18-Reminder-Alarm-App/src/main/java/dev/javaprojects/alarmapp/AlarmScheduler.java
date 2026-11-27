package dev.javaprojects.alarmapp;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;

/**
 * Single-thread event-driven alarm scheduler backed by a {@link ReentrantLock} and {@link
 * Condition}. Sleeps strictly via {@code Condition.await()} / {@code awaitNanos()} until the
 * earliest scheduled alarm or wake signal — zero busy-waiting or polling.
 */
public final class AlarmScheduler implements AutoCloseable {
  private final ReentrantLock lock = new ReentrantLock();
  private final Condition changed = lock.newCondition();
  private final Condition waitingStateChanged = lock.newCondition();

  private final Map<String, AlarmRule> alarms = new LinkedHashMap<>();
  private final Set<String> pendingAck = new HashSet<>();
  private final Map<String, Instant> lastMinuteFired = new HashMap<>();

  private final Clock clock;
  private final ZoneId zone;
  private final AudioPlayer audioPlayer;
  private final Consumer<AlarmRule> onRing;

  private Thread worker;
  private boolean started;
  private boolean stopped;
  private boolean currentlyAwaiting;
  private long wakeupCount;

  /** Creates a scheduler without auto-starting its background worker thread. */
  public AlarmScheduler(
      Clock clock, ZoneId zone, AudioPlayer audioPlayer, Consumer<AlarmRule> onRing) {
    this.clock = Objects.requireNonNull(clock, "clock");
    this.zone = Objects.requireNonNull(zone, "zone");
    this.audioPlayer = Objects.requireNonNull(audioPlayer, "audioPlayer");
    this.onRing = Objects.requireNonNull(onRing, "onRing");
  }

  /** Starts the background scheduler thread named {@code alarm-scheduler}. */
  public void start() {
    lock.lock();
    try {
      if (started) {
        return;
      }
      started = true;
      stopped = false;
      worker = new Thread(this::runLoop, "alarm-scheduler");
      worker.start();
    } finally {
      lock.unlock();
    }
  }

  /** Inserts or replaces an alarm rule and wakes any waiting scheduler cycle immediately. */
  public void addOrUpdate(AlarmRule rule) {
    Objects.requireNonNull(rule, "rule");
    lock.lock();
    try {
      alarms.put(rule.id(), rule);
      pendingAck.remove(rule.id());
      changed.signalAll();
    } finally {
      lock.unlock();
    }
  }

  /** Removes an alarm rule by id and wakes the scheduler immediately. */
  public boolean remove(String alarmId) {
    if (alarmId == null) {
      return false;
    }
    lock.lock();
    try {
      boolean removed = alarms.remove(alarmId) != null;
      pendingAck.remove(alarmId);
      lastMinuteFired.remove(alarmId);
      if (removed) {
        changed.signalAll();
      }
      return removed;
    } finally {
      lock.unlock();
    }
  }

  /** Thread-safe snapshot of all registered alarms in insertion order. */
  public List<AlarmRule> snapshot() {
    lock.lock();
    try {
      return List.copyOf(alarms.values());
    } finally {
      lock.unlock();
    }
  }

  /** Returns the currently ringing alarm awaiting {@code s = snooze, d = dismiss}, if any. */
  public Optional<AlarmRule> activeRinging() {
    lock.lock();
    try {
      for (String id : pendingAck) {
        AlarmRule rule = alarms.get(id);
        if (rule != null) {
          return Optional.of(rule);
        }
      }
      return Optional.empty();
    } finally {
      lock.unlock();
    }
  }

  /** Snoozes a ringing alarm for 5 minutes (up to max 3 times) and reschedules cleanly. */
  public AlarmRule snooze(String alarmId) {
    lock.lock();
    try {
      AlarmRule rule = alarms.get(alarmId);
      if (rule == null) {
        throw new AlarmException("Unknown alarm id: " + alarmId);
      }
      AlarmRule updated = rule.snoozeFrom(clock.instant());
      alarms.put(alarmId, updated);
      pendingAck.remove(alarmId);
      changed.signalAll();
      return updated;
    } finally {
      lock.unlock();
    }
  }

  /** Dismisses a ringing alarm, resetting its snooze counter cleanly. */
  public AlarmRule dismiss(String alarmId) {
    lock.lock();
    try {
      AlarmRule rule = alarms.get(alarmId);
      if (rule == null) {
        throw new AlarmException("Unknown alarm id: " + alarmId);
      }
      AlarmRule updated = rule.dismissed();
      alarms.put(alarmId, updated);
      pendingAck.remove(alarmId);
      changed.signalAll();
      return updated;
    } finally {
      lock.unlock();
    }
  }

  /** Wakes the scheduler after a test fake clock has been manually advanced. */
  public void signalClockAdvanced() {
    lock.lock();
    try {
      changed.signalAll();
    } finally {
      lock.unlock();
    }
  }

  /** Blocks until the worker thread enters {@code Condition.await*} (used in tests). */
  boolean awaitParkedState(Duration timeout) throws InterruptedException {
    long remainingNanos = timeout.toNanos();
    lock.lock();
    try {
      while (!currentlyAwaiting && !stopped && remainingNanos > 0L) {
        remainingNanos = waitingStateChanged.awaitNanos(remainingNanos);
      }
      return currentlyAwaiting;
    } finally {
      lock.unlock();
    }
  }

  long wakeupCount() {
    lock.lock();
    try {
      return wakeupCount;
    } finally {
      lock.unlock();
    }
  }

  boolean isAlive() {
    Thread thread;
    lock.lock();
    try {
      thread = worker;
    } finally {
      lock.unlock();
    }
    return thread != null && thread.isAlive();
  }

  /** Stops the scheduler thread cleanly and joins within at most 1 second. */
  public void stop() {
    Thread toJoin;
    lock.lock();
    try {
      stopped = true;
      changed.signalAll();
      toJoin = worker;
    } finally {
      lock.unlock();
    }
    if (toJoin != null) {
      try {
        toJoin.join(1000L);
        if (toJoin.isAlive()) {
          toJoin.interrupt();
          toJoin.join(500L);
        }
      } catch (InterruptedException ex) {
        Thread.currentThread().interrupt();
      }
    }
  }

  @Override
  public void close() {
    stop();
  }

  private void runLoop() {
    while (true) {
      final List<AlarmRule> dueNow = new ArrayList<>();
      lock.lock();
      try {
        while (!stopped) {
          Instant now = clock.instant();
          final Instant earliest = findDueOrNext(now, dueNow);
          if (!dueNow.isEmpty()) {
            break;
          }
          currentlyAwaiting = true;
          waitingStateChanged.signalAll();
          try {
            if (earliest == null) {
              changed.await();
            } else {
              long waitNanos = Duration.between(now, earliest).toNanos();
              if (waitNanos > 0L) {
                changed.awaitNanos(waitNanos);
              }
            }
          } finally {
            currentlyAwaiting = false;
            wakeupCount++;
          }
        }
        if (stopped) {
          return;
        }
      } catch (InterruptedException ex) {
        if (!stopped) {
          Thread.currentThread().interrupt();
        }
        return;
      } finally {
        lock.unlock();
      }

      for (AlarmRule due : dueNow) {
        audioPlayer.playTone(880, 250);
        onRing.accept(due);
      }
    }
  }

  private Instant findDueOrNext(Instant now, List<AlarmRule> dueNow) {
    Instant earliest = null;
    for (AlarmRule rule : alarms.values()) {
      if (!rule.enabled() || pendingAck.contains(rule.id())) {
        continue;
      }
      Optional<Instant> nextOpt = NextFire.computeNextFire(rule, now.minusNanos(1), zone);
      if (nextOpt.isEmpty()) {
        continue;
      }
      Instant fireAt = nextOpt.get();
      if (!fireAt.isAfter(now)) {
        Instant prevFired = lastMinuteFired.get(rule.id());
        if (rule.snoozedUntil() != null
            || prevFired == null
            || Duration.between(prevFired, fireAt).abs().toSeconds() >= 1L) {
          dueNow.add(rule);
          pendingAck.add(rule.id());
          lastMinuteFired.put(rule.id(), fireAt);
        } else {
          Optional<Instant> subsequent = NextFire.computeNextFire(rule, now, zone);
          if (subsequent.isPresent()
              && (earliest == null || subsequent.get().isBefore(earliest))) {
            earliest = subsequent.get();
          }
        }
      } else if (earliest == null || fireAt.isBefore(earliest)) {
        earliest = fireAt;
      }
    }
    return earliest;
  }
}
