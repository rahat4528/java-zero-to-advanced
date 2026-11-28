package dev.javaprojects.gpstracker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.io.PrintWriter;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Deterministic unit and integration tests for NMEA 0183, Haversine, geofencing, GPX, and TCP. */
final class GpsTrackerTest {

  @Test
  void londonToParisHaversineWithinHalfPercent() {
    double km = TrackAnalytics.haversineMeters(51.5074, -0.1278, 48.8566, 2.3522) / 1000.0;
    assertTrue(km > 341.0 && km < 346.0, "Expected ~343.5 km, got " + km);
  }

  @Test
  void nmeaGgaAndRmcParsingValidatesChecksumsAndRejectsVoidOrCorrupt() {
    String validRmc =
        NmeaParser.formatWithChecksum("GPRMC,123519,A,4807.0380,N,01131.0000,E,022.4,084.4,230394,003.1,W");
    String validGga =
        NmeaParser.formatWithChecksum("GPGGA,123519,4807.0380,N,01131.0000,E,1,08,0.9,545.4,M,46.9,M,,");
    String voidRmc =
        NmeaParser.formatWithChecksum("GPRMC,123520,V,4807.0380,N,01131.0000,E,000.0,084.4,230394,003.1,W");
    String badChecksum = validRmc.substring(0, validRmc.length() - 2) + "00";

    assertTrue(NmeaParser.verifyChecksum(validRmc));
    assertFalse(NmeaParser.verifyChecksum(badChecksum));

    NmeaParser parser = new NmeaParser();
    GpsFix f1 = parser.parseLine(validRmc);
    assertNotNull(f1);
    assertEquals(48.0 + 7.038 / 60.0, f1.latitudeDeg(), 1e-5);
    assertEquals(11.0 + 31.0 / 60.0, f1.longitudeDeg(), 1e-5);
    assertTrue(f1.speedMs() > 11.0);

    GpsFix f2 = parser.parseLine(validGga);
    assertNotNull(f2);
    assertEquals(545.4, f2.altitudeMeters(), 0.01);
    assertEquals(8, f2.satellites());

    assertNull(parser.parseLine(badChecksum));
    assertNull(parser.parseLine(voidRmc));
  }

  @Test
  void smoothedElevationDampensNoiseAndStationaryFilterSeparatesStops() {
    Instant t0 = Instant.parse("2026-04-01T08:00:00Z");
    List<GpsFix> noisyAndStopped = new ArrayList<>();
    // 14 stationary points (speed 0.1 m/s for 13 seconds) with +/- 0.4 m sawtooth elevation jitter
    for (int i = 0; i < 14; i++) {
      double jitterAlt = 100.0 + (i % 2 == 0 ? 0.4 : -0.4);
      noisyAndStopped.add(new GpsFix(t0.plusSeconds(i), 51.5000, -0.1200, jitterAlt, 0.1, 8, true));
    }
    // 5 moving climbing points (+5m per step)
    for (int i = 0; i < 5; i++) {
      noisyAndStopped.add(
          new GpsFix(
              t0.plusSeconds(14 + i),
              51.5000 + (i + 1) * 0.0005,
              -0.1200,
              105.0 + i * 5.0,
              4.0,
              9,
              true));
    }

    TrackAnalytics.TrackSummary sum = TrackAnalytics.summarize(noisyAndStopped);
    assertTrue(sum.stationarySeconds() >= 13L);
    assertTrue(sum.movingSeconds() >= 5L);
    assertTrue(
        sum.smoothedElevationGainMeters() > 15.0 && sum.smoothedElevationGainMeters() < 26.0,
        "Expected smooth climb ~20m, got " + sum.smoothedElevationGainMeters());
  }

  @Test
  void geofenceEnterExitAndGpxCsvSvgTcpFileReplay(@TempDir Path tempDir) throws Exception {
    GeofenceMonitor monitor =
        new GeofenceMonitor(List.of(new GeofenceMonitor.Geofence("ZoneA", 51.5000, -0.1200, 150.0)));
    Instant t0 = Instant.parse("2026-04-01T09:00:00Z");
    // Outside -> Inside -> Outside
    GpsFix out1 = new GpsFix(t0, 51.4950, -0.1200, 10, 5, 8, true);
    GpsFix in = new GpsFix(t0.plusSeconds(5), 51.5001, -0.1200, 12, 5, 8, true);
    GpsFix out2 = new GpsFix(t0.plusSeconds(10), 51.5050, -0.1200, 14, 5, 8, true);

    assertTrue(monitor.evaluate(out1).isEmpty());
    var enterEvents = monitor.evaluate(in);
    assertEquals(1, enterEvents.size());
    assertEquals(GeofenceMonitor.Transition.ENTER, enterEvents.get(0).transition());
    var exitEvents = monitor.evaluate(out2);
    assertEquals(1, exitEvents.size());
    assertEquals(GeofenceMonitor.Transition.EXIT, exitEvents.get(0).transition());

    // GPX 1.1, CSV, SVG export
    Path gpx = tempDir.resolve("route.gpx");
    Path csv = tempDir.resolve("route.csv");
    Path svg = tempDir.resolve("route.svg");
    List<GpsFix> route = List.of(out1, in, out2);
    TrackExporter.exportGpx("Zone Test", route, gpx);
    TrackExporter.exportCsv(route, csv);
    TrackExporter.exportSvg(
        route, List.of(new GeofenceMonitor.Geofence("ZoneA", 51.5000, -0.1200, 150.0)), 640, 400,
        svg);

    String gpxXml = Files.readString(gpx, StandardCharsets.UTF_8);
    assertTrue(gpxXml.contains("http://www.topografix.com/GPX/1/1") && gpxXml.contains("<trkpt"));
    assertTrue(Files.readString(csv, StandardCharsets.UTF_8).contains("timestamp_utc,latitude"));
    assertTrue(Files.readString(svg, StandardCharsets.UTF_8).contains("<polyline"));

    // TCP loopback PositionSource test
    CountDownLatch listening = new CountDownLatch(1);
    List<String> sent = PositionSources.SimulatedPositionSource.generateSyntheticRoute(4);
    try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
      Thread sender =
          new Thread(
              () -> {
                try {
                  listening.countDown();
                  try (Socket client = server.accept();
                      PrintWriter pw =
                          new PrintWriter(client.getOutputStream(), true, StandardCharsets.US_ASCII)) {
                    for (String s : sent) {
                      pw.println(s);
                    }
                  }
                } catch (IOException ignored) {
                  // Expected once client closes.
                }
              });
      sender.start();
      assertTrue(listening.await(2, TimeUnit.SECONDS));

      NmeaParser tcpParser = new NmeaParser();
      int parsedCount = 0;
      try (PositionSource tcp =
          new PositionSources.TcpPositionSource("127.0.0.1", server.getLocalPort(), 3000)) {
        Optional<String> line;
        while ((line = tcp.nextSentence()).isPresent()) {
          if (tcpParser.parseLine(line.get()) != null) {
            parsedCount++;
          }
        }
      }
      sender.join(2000);
      assertEquals(sent.size(), parsedCount);
    }

    // File replay (10x style low-latency delay)
    Path nmeaFile = tempDir.resolve("sample.nmea");
    Files.write(nmeaFile, sent, StandardCharsets.UTF_8);
    int replayed = 0;
    try (PositionSource fileSrc = new PositionSources.FilePositionSource(nmeaFile, 1L)) {
      while (fileSrc.nextSentence().isPresent()) {
        replayed++;
      }
    }
    assertEquals(sent.size(), replayed);
  }

  @Test
  void swingGpsTrackerFrameSmokeTest() throws Exception {
    Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
    SwingUtilities.invokeAndWait(
        () -> {
          GpsTrackerFrame frame = new GpsTrackerFrame();
          frame.setVisible(true);
          frame.dispose();
        });
  }
}
