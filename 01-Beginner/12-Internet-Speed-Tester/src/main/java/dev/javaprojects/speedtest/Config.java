package dev.javaprojects.speedtest;

import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Objects;
import java.util.Properties;

/** Speed-test configuration loaded from {@code config.properties} or bundled defaults. */
public record Config(
    URI pingUrl,
    URI downloadUrl,
    int pingCount,
    Duration requestTimeout,
    Duration maxDownloadDuration) {
  /** Validates configuration values. */
  public Config {
    Objects.requireNonNull(pingUrl, "pingUrl must not be null");
    Objects.requireNonNull(downloadUrl, "downloadUrl must not be null");
    Objects.requireNonNull(requestTimeout, "requestTimeout must not be null");
    Objects.requireNonNull(maxDownloadDuration, "maxDownloadDuration must not be null");
    if (pingCount <= 0) {
      throw new SpeedTestException("ping.count must be positive");
    }
    if (requestTimeout.isNegative() || requestTimeout.isZero()) {
      throw new SpeedTestException("timeout.seconds must be positive");
    }
    if (maxDownloadDuration.isNegative() || maxDownloadDuration.isZero()) {
      throw new SpeedTestException("download.max.seconds must be positive");
    }
  }

  /**
   * Loads configuration from {@code path} if present, otherwise bundled {@code /config.properties}.
   */
  public static Config load(Path path) throws IOException {
    Properties props = new Properties();
    if (path != null && Files.exists(path)) {
      try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
        props.load(reader);
      }
    } else {
      try (InputStream in = Config.class.getResourceAsStream("/config.properties")) {
        if (in != null) {
          props.load(in);
        }
      }
    }
    URI pingUri =
        URI.create(
            props.getProperty("ping.url", "https://speed.cloudflare.com/__down?bytes=0").trim());
    URI downloadUri =
        URI.create(
            props
                .getProperty("download.url", "https://speed.cloudflare.com/__down?bytes=5000000")
                .trim());
    int count = Integer.parseInt(props.getProperty("ping.count", "5").trim());
    long timeoutSec = Long.parseLong(props.getProperty("timeout.seconds", "5").trim());
    long maxDownloadSec = Long.parseLong(props.getProperty("download.max.seconds", "10").trim());
    return new Config(
        pingUri,
        downloadUri,
        count,
        Duration.ofSeconds(timeoutSec),
        Duration.ofSeconds(maxDownloadSec));
  }
}
