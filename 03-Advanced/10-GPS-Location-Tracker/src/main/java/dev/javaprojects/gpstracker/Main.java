package dev.javaprojects.gpstracker;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Stream;
import javax.swing.SwingUtilities;

/** Entry point supporting {@code --demo}, {@code --ports}, {@code --parse}, and Swing UI. */
public final class Main {
  private Main() {}

  /** CLI and Swing application entry point. */
  public static void main(String[] args) {
    try {
      run(args);
    } catch (GpsException ex) {
      System.err.println("Error: " + ex.getMessage());
      System.exit(2);
    }
  }

  static void run(String[] args) {
    if (args.length == 0) {
      SwingUtilities.invokeLater(() -> new GpsTrackerFrame().setVisible(true));
      return;
    }

    switch (args[0]) {
      case "-h", "--help" -> printUsage();
      case "--demo" -> runDemo();
      case "--ports" -> {
        List<String> ports = PositionSources.listSerialPortDescriptors();
        System.out.println("SerialPortsFound=" + ports.size());
        for (String p : ports) {
          System.out.println(" - " + p);
        }
      }
      case "--parse" -> {
        if (args.length < 2) {
          throw new GpsException("Missing NMEA file path after --parse");
        }
        parseFile(Path.of(args[1]));
      }
      default -> throw new GpsException("Unknown option: " + args[0]);
    }
  }

  private static void parseFile(Path file) {
    NmeaParser parser = new NmeaParser();
    List<GpsFix> fixes = new ArrayList<>();
    try (PositionSource src = new PositionSources.FilePositionSource(file, 0L)) {
      Optional<String> line;
      while ((line = src.nextSentence()).isPresent()) {
        GpsFix fix = parser.parseLine(line.get());
        if (fix != null) {
          fixes.add(fix);
        }
      }
      TrackAnalytics.TrackSummary sum = TrackAnalytics.summarize(fixes);
      System.out.printf(
          Locale.ROOT,
          "Fixes=%d DistanceMeters=%.1f GainMeters=%.1f MovingSecs=%d StationarySecs=%d%n",
          sum.pointCount(),
          sum.totalDistanceMeters(),
          sum.smoothedElevationGainMeters(),
          sum.movingSeconds(),
          sum.stationarySeconds());
    } catch (IOException ex) {
      throw new GpsException("Failed reading NMEA file: " + file, ex);
    }
  }

  private static void runDemo() {
    double londonParisKm = TrackAnalytics.haversineMeters(51.5074, -0.1278, 48.8566, 2.3522) / 1000.0;
    NmeaParser parser = new NmeaParser();
    List<GeofenceMonitor.Geofence> fences =
        List.of(new GeofenceMonitor.Geofence("CentralHub", 51.5040, -0.1195, 220.0));
    GeofenceMonitor monitor = new GeofenceMonitor(fences);
    List<GpsFix> fixes = new ArrayList<>();
    List<GeofenceMonitor.GeofenceEvent> events = new ArrayList<>();

    try (PositionSource sim = new PositionSources.SimulatedPositionSource(25, 0L)) {
      Optional<String> line;
      while ((line = sim.nextSentence()).isPresent()) {
        GpsFix fix = parser.parseLine(line.get());
        if (fix != null) {
          fixes.add(fix);
          events.addAll(monitor.evaluate(fix));
        }
      }
    } catch (IOException ex) {
      throw new GpsException("Simulation failed", ex);
    }

    TrackAnalytics.TrackSummary summary = TrackAnalytics.summarize(fixes);
    Path tmp = null;
    try {
      tmp = Files.createTempDirectory("gps-demo-");
      Path gpx = tmp.resolve("track.gpx");
      Path svg = tmp.resolve("track.svg");
      TrackExporter.exportGpx("Simulated Demo", fixes, gpx);
      TrackExporter.exportSvg(fixes, fences, 640, 360, svg);

      System.out.printf(
          Locale.ROOT,
          "LondonParisKm=%.1f Fixes=%d DistanceM=%.1f StationarySecs=%d GeofenceEvents=%d "
              + "GpxBytes=%d SvgBytes=%d%n",
          londonParisKm,
          summary.pointCount(),
          summary.totalDistanceMeters(),
          summary.stationarySeconds(),
          events.size(),
          Files.size(gpx),
          Files.size(svg));
    } catch (IOException ex) {
      throw new GpsException("Demo export failed", ex);
    } finally {
      deleteTree(tmp);
    }
  }

  private static void deleteTree(Path root) {
    if (root == null || !Files.exists(root)) {
      return;
    }
    try (Stream<Path> walk = Files.walk(root)) {
      walk.sorted(Comparator.reverseOrder())
          .forEach(
              p -> {
                try {
                  Files.deleteIfExists(p);
                } catch (IOException ignored) {
                  // Best-effort temp cleanup.
                }
              });
    } catch (IOException ignored) {
      // Best-effort cleanup.
    }
  }

  private static void printUsage() {
    System.out.println(
        """
        Usage: java -jar gps-location-tracker-1.0.0.jar [options]
          (no args)         Launch Swing GPS Track Plotter & NMEA Replay GUI
          --demo            Run London-Paris distance, NMEA, geofence, and GPX/SVG export demo
          --parse <file>    Parse NMEA GGA/RMC file and print track analytics
          --ports           List detected serial ports via jSerialComm
          -h, --help        Show usage help
        """);
  }
}
