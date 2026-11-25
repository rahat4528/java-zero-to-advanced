package dev.javaprojects.speedtest;

import java.io.IOException;
import java.net.UnknownHostException;
import java.net.http.HttpTimeoutException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Orchestrates latency probes, download measurement, and CSV history persistence. */
public final class SpeedTestRunner {
  private final Config config;
  private final HttpGateway gateway;
  private final HistoryStore historyStore;
  private final Clock clock;

  /** Creates a speed-test runner from explicit dependencies. */
  public SpeedTestRunner(
      Config config, HttpGateway gateway, HistoryStore historyStore, Clock clock) {
    this.config = Objects.requireNonNull(config, "config must not be null");
    this.gateway = Objects.requireNonNull(gateway, "gateway must not be null");
    this.historyStore = Objects.requireNonNull(historyStore, "historyStore must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  /** Executes HEAD latency probes and download throughput measurement, then appends history. */
  public HistoryStore.SpeedTestReport run(
      String modeLabel, HttpGateway.ProgressListener progressListener) {
    List<Long> rtts = new ArrayList<>(config.pingCount());
    try {
      for (int i = 0; i < config.pingCount(); i++) {
        HttpGateway.LatencyProbeResult probe =
            gateway.head(config.pingUrl(), config.requestTimeout());
        rtts.add(probe.elapsedNanos());
      }
      SpeedCalculator.LatencyStats latency = SpeedCalculator.computeLatency(rtts);
      HttpGateway.DownloadOutcome download =
          gateway.download(
              config.downloadUrl(),
              config.requestTimeout(),
              config.maxDownloadDuration(),
              progressListener);
      double seconds = download.elapsedNanos() / 1_000_000_000.0;
      double mbps = SpeedCalculator.computeMbps(download.bytesRead(), download.elapsedNanos());
      HistoryStore.SpeedTestReport report =
          new HistoryStore.SpeedTestReport(
              clock.instant(),
              modeLabel,
              latency,
              download.bytesRead(),
              seconds,
              mbps,
              download.cappedByTimeLimit());
      historyStore.append(report);
      return report;
    } catch (HttpTimeoutException ex) {
      throw new SpeedTestException("Request timed out: " + ex.getMessage(), ex);
    } catch (UnknownHostException ex) {
      throw new SpeedTestException("Unreachable host: " + ex.getMessage(), ex);
    } catch (IOException ex) {
      throw new SpeedTestException("Network or storage error: " + ex.getMessage(), ex);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new SpeedTestException("Speed test interrupted", ex);
    }
  }
}
