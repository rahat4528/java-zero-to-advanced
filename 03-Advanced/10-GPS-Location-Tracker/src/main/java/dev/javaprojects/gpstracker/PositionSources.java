package dev.javaprojects.gpstracker;

import com.fazecast.jSerialComm.SerialPort;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/** Concrete {@link PositionSource} implementations: Serial (jSerialComm), TCP, File, Simulator. */
public final class PositionSources {
  private PositionSources() {}

  /** Enumerates detected host serial port descriptors cleanly via {@code jSerialComm}. */
  public static List<String> listSerialPortDescriptors() {
    SerialPort[] ports = SerialPort.getCommPorts();
    List<String> names = new ArrayList<>(ports.length);
    for (SerialPort p : ports) {
      names.add(p.getSystemPortName() + " (" + p.getDescriptivePortName() + ")");
    }
    return List.copyOf(names);
  }

  /** Hardware serial UART/USB NMEA source backed by {@code com.fazecast:jSerialComm}. */
  public static final class SerialPositionSource implements PositionSource {
    private final SerialPort port;
    private final BufferedReader reader;

    /** Opens a serial port cleanly at the specified baud rate and read timeout. */
    public SerialPositionSource(String portDescriptor, int baudRate, int readTimeoutMs) {
      Objects.requireNonNull(portDescriptor, "portDescriptor");
      this.port = SerialPort.getCommPort(portDescriptor);
      this.port.setBaudRate(baudRate);
      this.port.setComPortTimeouts(
          SerialPort.TIMEOUT_READ_SEMI_BLOCKING, Math.max(250, readTimeoutMs), 0);
      if (!this.port.openPort()) {
        throw new GpsException("Cannot open serial port: " + portDescriptor);
      }
      this.reader =
          new BufferedReader(
              new InputStreamReader(this.port.getInputStream(), StandardCharsets.US_ASCII));
    }

    @Override
    public String name() {
      return "Serial[" + port.getSystemPortName() + "]";
    }

    @Override
    public Optional<String> nextSentence() throws IOException {
      String line = reader.readLine();
      return Optional.ofNullable(line);
    }

    @Override
    public void close() throws IOException {
      reader.close();
      port.closePort();
    }
  }

  /** TCP socket NMEA stream client with connect and SO_TIMEOUT safeguards. */
  public static final class TcpPositionSource implements PositionSource {
    private final String endpoint;
    private final Socket socket;
    private final BufferedReader reader;

    /** Connects cleanly to an NMEA TCP server. */
    public TcpPositionSource(String host, int port, int timeoutMs) throws IOException {
      Objects.requireNonNull(host, "host");
      this.endpoint = host + ":" + port;
      this.socket = new Socket();
      this.socket.connect(new InetSocketAddress(host, port), timeoutMs);
      this.socket.setSoTimeout(timeoutMs);
      this.reader =
          new BufferedReader(
              new InputStreamReader(this.socket.getInputStream(), StandardCharsets.US_ASCII));
    }

    @Override
    public String name() {
      return "TCP[" + endpoint + "]";
    }

    @Override
    public Optional<String> nextSentence() throws IOException {
      return Optional.ofNullable(reader.readLine());
    }

    @Override
    public void close() throws IOException {
      try {
        reader.close();
      } finally {
        socket.close();
      }
    }
  }

  /** Recorded NMEA text file replay supporting configurable playback delay (1x, 10x, 0ms). */
  public static final class FilePositionSource implements PositionSource {
    private final Path file;
    private final BufferedReader reader;
    private final long delayMs;

    /** Opens an NMEA log file for replay at {@code delayMs} per line. */
    public FilePositionSource(Path file, long delayMs) throws IOException {
      this.file = Objects.requireNonNull(file, "file");
      this.delayMs = Math.max(0L, delayMs);
      this.reader = Files.newBufferedReader(file, StandardCharsets.US_ASCII);
    }

    @Override
    public String name() {
      return "File[" + file.getFileName() + "]";
    }

    @Override
    public Optional<String> nextSentence() throws IOException {
      if (delayMs > 0L) {
        try {
          Thread.sleep(delayMs);
        } catch (InterruptedException ex) {
          Thread.currentThread().interrupt();
          return Optional.empty();
        }
      }
      return Optional.ofNullable(reader.readLine());
    }

    @Override
    public void close() throws IOException {
      reader.close();
    }
  }

  /** Deterministic NMEA sentence generator emitting a synthetic trajectory with valid checksums. */
  public static final class SimulatedPositionSource implements PositionSource {
    private final List<String> lines;
    private final long delayMs;
    private int cursor;

    /** Generates {@code count} synthetic GGA+RMC NMEA sentence pairs around an urban loop. */
    public SimulatedPositionSource(int count, long delayMs) {
      this.delayMs = Math.max(0L, delayMs);
      this.lines = generateSyntheticRoute(count);
    }

    @Override
    public String name() {
      return "Simulator";
    }

    @Override
    public Optional<String> nextSentence() {
      if (cursor >= lines.size()) {
        return Optional.empty();
      }
      if (delayMs > 0L) {
        try {
          Thread.sleep(delayMs);
        } catch (InterruptedException ex) {
          Thread.currentThread().interrupt();
          return Optional.empty();
        }
      }
      return Optional.of(lines.get(cursor++));
    }

    @Override
    public void close() {
      // Nothing external to release.
    }

    /** Generates valid checksummed GGA and RMC sentences crossing through sample coordinates. */
    public static List<String> generateSyntheticRoute(int steps) {
      List<String> result = new ArrayList<>(steps * 2);
      Instant start = Instant.parse("2026-04-01T08:00:00Z");
      double baseLat = 51.5000;
      double baseLon = -0.1200;

      for (int i = 0; i < steps; i++) {
        double lat = baseLat + i * 0.0008;
        double lon = baseLon + Math.sin(i * 0.35) * 0.0012;
        double alt = 25.0 + i * 0.6;
        double knots = (i >= steps / 2 && i < steps / 2 + 12) ? 0.2 : 8.5;
        ZonedDateTime zdt = start.plusSeconds(i).atZone(ZoneOffset.UTC);
        String timeStr =
            String.format(
                Locale.ROOT, "%02d%02d%02d", zdt.getHour(), zdt.getMinute(), zdt.getSecond());
        String dateStr =
            String.format(
                Locale.ROOT,
                "%02d%02d%02d",
                zdt.getDayOfMonth(),
                zdt.getMonthValue(),
                zdt.getYear() % 100);
        String nmeaLat = toNmeaCoord(Math.abs(lat), false);
        String latH = lat >= 0 ? "N" : "S";
        String nmeaLon = toNmeaCoord(Math.abs(lon), true);
        String lonH = lon >= 0 ? "E" : "W";

        String rmcBody =
            String.format(
                Locale.ROOT,
                "GPRMC,%s,A,%s,%s,%s,%s,%.2f,45.0,%s,,,A",
                timeStr,
                nmeaLat,
                latH,
                nmeaLon,
                lonH,
                knots,
                dateStr);
        String ggaBody =
            String.format(
                Locale.ROOT,
                "GPGGA,%s,%s,%s,%s,%s,1,09,0.9,%.1f,M,46.9,M,,",
                timeStr,
                nmeaLat,
                latH,
                nmeaLon,
                lonH,
                alt);
        result.add(NmeaParser.formatWithChecksum(rmcBody));
        result.add(NmeaParser.formatWithChecksum(ggaBody));
      }
      return List.copyOf(result);
    }

    private static String toNmeaCoord(double absDeg, boolean lon) {
      int deg = (int) absDeg;
      double mins = (absDeg - deg) * 60.0;
      String fmt = lon ? "%03d%07.4f" : "%02d%07.4f";
      return String.format(Locale.ROOT, fmt, deg, mins);
    }
  }
}
