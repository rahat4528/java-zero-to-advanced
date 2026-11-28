package dev.javaprojects.autoscheduler;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** Background scheduler daemon recovering stale jobs, enforcing grace policies, and publishing. */
public final class SchedulerEngine implements AutoCloseable {
  private final String workerId;
  private final PostRepository repository;
  private final Map<String, PublishChannel> channels;
  private final Clock clock;
  private final Duration staleLease;
  private final AtomicBoolean running = new AtomicBoolean(false);
  private ScheduledExecutorService executor;
  private Thread shutdownHook;

  /** Constructs a scheduler engine wired to repository, channels, clock, and lease threshold. */
  public SchedulerEngine(
      String workerId,
      PostRepository repository,
      Map<String, PublishChannel> channels,
      Clock clock,
      Duration staleLease) {
    this.workerId = Objects.requireNonNull(workerId, "workerId");
    this.repository = Objects.requireNonNull(repository, "repository");
    this.channels = Map.copyOf(Objects.requireNonNull(channels, "channels"));
    this.clock = Objects.requireNonNull(clock, "clock");
    this.staleLease = Objects.requireNonNull(staleLease, "staleLease");
  }

  /** Executes one synchronous recovery + drain tick over all due pending posts. */
  public int runTick() {
    Instant now = Instant.now(clock);
    repository.recoverStaleProcessing(now, staleLease);

    int processed = 0;
    PostRepository.ScheduledPost post;
    while ((post = repository.claimNextDue(workerId, now)) != null) {
      processed++;
      processClaimed(post, now);
    }
    return processed;
  }

  /** Starts background polling daemon and installs clean JVM shutdown hook. */
  public void startDaemon(Duration pollInterval) {
    if (!running.compareAndSet(false, true)) {
      return;
    }
    executor =
        Executors.newSingleThreadScheduledExecutor(
            r -> {
              Thread t = new Thread(r, "aps-scheduler-" + workerId);
              t.setDaemon(false);
              return t;
            });
    executor.scheduleWithFixedDelay(
        this::runTick, 0L, Math.max(50L, pollInterval.toMillis()), TimeUnit.MILLISECONDS);
    shutdownHook = new Thread(this::close, "aps-shutdown-hook");
    Runtime.getRuntime().addShutdownHook(shutdownHook);
  }

  @Override
  public void close() {
    running.set(false);
    if (shutdownHook != null) {
      try {
        Runtime.getRuntime().removeShutdownHook(shutdownHook);
      } catch (IllegalStateException ignored) {
        // Already inside JVM shutdown sequence.
      }
      shutdownHook = null;
    }
    if (executor != null) {
      executor.shutdown();
      try {
        if (!executor.awaitTermination(3, TimeUnit.SECONDS)) {
          executor.shutdownNow();
        }
      } catch (InterruptedException ex) {
        Thread.currentThread().interrupt();
        executor.shutdownNow();
      }
      executor = null;
    }
  }

  private void processClaimed(PostRepository.ScheduledPost post, Instant now) {
    Instant scheduledAt = Instant.parse(post.nextRunUtc());
    boolean beyondGrace =
        post.graceSeconds() >= 0 && now.isAfter(scheduledAt.plusSeconds(post.graceSeconds()));

    if (beyondGrace && post.missedPolicy() == MissedPolicy.SKIP_TO_NEXT && post.cronExpr() != null) {
      ZonedDateTime next =
          CronSchedule.parse(post.cronExpr())
              .nextAfter(ZonedDateTime.ofInstant(now, ZoneOffset.UTC));
      repository.advanceSkippedCron(post.id(), next.toInstant().toString());
      return;
    }

    PublishChannel channel = channels.get(post.channelName());
    if (channel == null) {
      repository.markAttemptFailed(
          post.id(),
          post.maxAttempts(),
          post.maxAttempts(),
          now,
          "Unknown publish channel: " + post.channelName());
      return;
    }

    try {
      String receipt = channel.publish(post.id(), post.title(), post.body(), scheduledAt);
      String nextCronUtc = null;
      if (post.cronExpr() != null) {
        nextCronUtc =
            CronSchedule.parse(post.cronExpr())
                .nextAfter(ZonedDateTime.ofInstant(now, ZoneOffset.UTC))
                .toInstant()
                .toString();
      }
      repository.markDelivered(post.id(), post.channelName(), receipt, now, nextCronUtc);
    } catch (Exception ex) {
      int nextAttempt = post.attempts() + 1;
      Instant retryAt = now.plusSeconds(Math.min(300L, 10L * nextAttempt));
      repository.markAttemptFailed(post.id(), nextAttempt, post.maxAttempts(), retryAt, ex.getMessage());
    }
  }
}
