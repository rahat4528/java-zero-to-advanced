package dev.javaprojects.orbrush;

import java.util.Objects;
import java.util.Random;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Deterministic network impairment simulator injecting configurable one-way latency, jitter, and
 * random packet loss cleanly during UDP transport tests.
 */
public final class NetSim implements AutoCloseable {
  private final long baseLatencyMs;
  private final long jitterMs;
  private final double lossProbability;
  private final Random rng;
  private final ScheduledExecutorService scheduler;
  private volatile boolean closed;

  /** Constructs a pass-through (zero-impairment) simulator when running on clean LAN. */
  public static NetSim passThrough() {
    return new NetSim(0L, 0L, 0.0, new Random(1L));
  }

  /** Constructs an impairment simulator with base latency, random jitter, and drop ratio. */
  public NetSim(long baseLatencyMs, long jitterMs, double lossProbability, Random rng) {
    if (baseLatencyMs < 0L || jitterMs < 0L || lossProbability < 0.0 || lossProbability > 1.0) {
      throw new OrbRushException("Invalid NetSim parameters");
    }
    this.baseLatencyMs = baseLatencyMs;
    this.jitterMs = jitterMs;
    this.lossProbability = lossProbability;
    this.rng = Objects.requireNonNull(rng, "rng");
    if (baseLatencyMs == 0L && jitterMs == 0L) {
      this.scheduler = null;
    } else {
      this.scheduler =
          Executors.newSingleThreadScheduledExecutor(
              r -> {
                Thread t = new Thread(r, "orbrush-netsim");
                t.setDaemon(true);
                return t;
              });
    }
  }

  /** Delivers {@code packet} synchronously or after simulated delay unless dropped. */
  public void send(byte[] packet, Consumer<byte[]> sink) {
    Objects.requireNonNull(packet, "packet");
    Objects.requireNonNull(sink, "sink");
    if (closed) {
      return;
    }
    synchronized (rng) {
      if (lossProbability > 0.0 && rng.nextDouble() < lossProbability) {
        return;
      }
      long extra = jitterMs == 0L ? 0L : rng.nextLong(jitterMs + 1L);
      long delayMs = baseLatencyMs + extra;
      if (delayMs == 0L || scheduler == null) {
        sink.accept(packet);
      } else {
        byte[] copy = packet.clone();
        scheduler.schedule(
            () -> {
              if (!closed) {
                sink.accept(copy);
              }
            },
            delayMs,
            TimeUnit.MILLISECONDS);
      }
    }
  }

  @Override
  public void close() {
    closed = true;
    if (scheduler != null) {
      scheduler.shutdownNow();
    }
  }
}
