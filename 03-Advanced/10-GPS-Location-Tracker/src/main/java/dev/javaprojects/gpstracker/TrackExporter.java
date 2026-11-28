package dev.javaprojects.gpstracker;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import javax.xml.stream.XMLOutputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;

/** Exports GPS fix trajectories to GPX 1.1 ({@link XMLStreamWriter}), CSV, and SVG plots. */
public final class TrackExporter {
  private static final String GPX_NS = "http://www.topografix.com/GPX/1/1";

  private TrackExporter() {}

  /** Writes a standards-compliant GPX 1.1 track file via StAX {@link XMLStreamWriter}. */
  public static void exportGpx(String trackName, List<GpsFix> fixes, Path target) {
    Objects.requireNonNull(trackName, "trackName");
    Objects.requireNonNull(fixes, "fixes");
    Objects.requireNonNull(target, "target");
    try {
      if (target.getParent() != null) {
        Files.createDirectories(target.getParent());
      }
      XMLOutputFactory factory = XMLOutputFactory.newInstance();
      try (BufferedWriter writer = Files.newBufferedWriter(target, StandardCharsets.UTF_8)) {
        XMLStreamWriter xml = factory.createXMLStreamWriter(writer);
        try {
          xml.writeStartDocument("UTF-8", "1.0");
          xml.writeStartElement("gpx");
          xml.writeDefaultNamespace(GPX_NS);
          xml.writeAttribute("version", "1.1");
          xml.writeAttribute("creator", "10-GPS-Location-Tracker");

          xml.writeStartElement("trk");
          xml.writeStartElement("name");
          xml.writeCharacters(trackName);
          xml.writeEndElement();
          xml.writeStartElement("trkseg");

          for (GpsFix fix : fixes) {
            if (!fix.valid()) {
              continue;
            }
            xml.writeStartElement("trkpt");
            xml.writeAttribute("lat", String.format(Locale.ROOT, "%.7f", fix.latitudeDeg()));
            xml.writeAttribute("lon", String.format(Locale.ROOT, "%.7f", fix.longitudeDeg()));

            xml.writeStartElement("ele");
            xml.writeCharacters(String.format(Locale.ROOT, "%.2f", fix.altitudeMeters()));
            xml.writeEndElement();

            xml.writeStartElement("time");
            xml.writeCharacters(fix.timestamp().toString());
            xml.writeEndElement();

            xml.writeEndElement();
          }

          xml.writeEndElement();
          xml.writeEndElement();
          xml.writeEndElement();
          xml.writeEndDocument();
          xml.flush();
        } finally {
          xml.close();
        }
      }
    } catch (IOException | XMLStreamException ex) {
      throw new GpsException("Failed writing GPX file: " + target, ex);
    }
  }

  /** Exports valid GPS fixes as UTF-8 CSV rows. */
  public static void exportCsv(List<GpsFix> fixes, Path target) {
    Objects.requireNonNull(fixes, "fixes");
    Objects.requireNonNull(target, "target");
    try {
      if (target.getParent() != null) {
        Files.createDirectories(target.getParent());
      }
      try (BufferedWriter writer = Files.newBufferedWriter(target, StandardCharsets.UTF_8)) {
        writer.write("timestamp_utc,latitude,longitude,altitude_m,speed_ms,satellites\n");
        for (GpsFix fix : fixes) {
          if (!fix.valid()) {
            continue;
          }
          writer.write(
              String.format(
                  Locale.ROOT,
                  "%s,%.7f,%.7f,%.2f,%.2f,%d%n",
                  fix.timestamp().toString(),
                  fix.latitudeDeg(),
                  fix.longitudeDeg(),
                  fix.altitudeMeters(),
                  fix.speedMs(),
                  fix.satellites()));
        }
      }
    } catch (IOException ex) {
      throw new GpsException("Failed writing CSV track: " + target, ex);
    }
  }

  /** Renders an equirectangular vector SVG plot of trajectory points and circular geofences. */
  public static void exportSvg(
      List<GpsFix> fixes,
      List<GeofenceMonitor.Geofence> geofences,
      int width,
      int height,
      Path target) {
    Objects.requireNonNull(fixes, "fixes");
    Objects.requireNonNull(geofences, "geofences");
    Objects.requireNonNull(target, "target");
    if (fixes.isEmpty()) {
      throw new GpsException("Cannot export SVG plot for empty GPS track.");
    }

    double minLat = Double.POSITIVE_INFINITY;
    double maxLat = Double.NEGATIVE_INFINITY;
    double minLon = Double.POSITIVE_INFINITY;
    double maxLon = Double.NEGATIVE_INFINITY;
    for (GpsFix f : fixes) {
      minLat = Math.min(minLat, f.latitudeDeg());
      maxLat = Math.max(maxLat, f.latitudeDeg());
      minLon = Math.min(minLon, f.longitudeDeg());
      maxLon = Math.max(maxLon, f.longitudeDeg());
    }
    double meanLatRad = Math.toRadians((minLat + maxLat) / 2.0);
    double cosLat = Math.max(0.2, Math.cos(meanLatRad));
    double spanX = Math.max(1e-5, (maxLon - minLon) * cosLat);
    double spanY = Math.max(1e-5, maxLat - minLat);
    int pad = 28;
    double scale = Math.min((width - 2.0 * pad) / spanX, (height - 2.0 * pad) / spanY);

    StringBuilder svg = new StringBuilder();
    svg.append(
        String.format(
            Locale.ROOT,
            "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"%d\" height=\"%d\" "
                + "viewBox=\"0 0 %d %d\">\n"
                + "  <rect width=\"100%%\" height=\"100%%\" fill=\"#f8fafc\"/>\n",
            width,
            height,
            width,
            height));

    for (GeofenceMonitor.Geofence fence : geofences) {
      double fx = pad + (fence.centerLon() - minLon) * cosLat * scale;
      double fy = height - pad - (fence.centerLat() - minLat) * scale;
      double degPerMeterLat = 1.0 / 111_320.0;
      double rPx = Math.max(6.0, fence.radiusMeters() * degPerMeterLat * scale);
      svg.append(
          String.format(
              Locale.ROOT,
              "  <circle cx=\"%.1f\" cy=\"%.1f\" r=\"%.1f\" fill=\"rgba(234,88,12,0.12)\" "
                  + "stroke=\"#ea580c\" stroke-dasharray=\"5,4\"/>\n",
              fx,
              fy,
              rPx));
    }

    StringBuilder pts = new StringBuilder();
    for (GpsFix f : fixes) {
      double px = pad + (f.longitudeDeg() - minLon) * cosLat * scale;
      double py = height - pad - (f.latitudeDeg() - minLat) * scale;
      if (pts.length() > 0) {
        pts.append(' ');
      }
      pts.append(String.format(Locale.ROOT, "%.1f,%.1f", px, py));
    }
    svg.append(
        String.format(
            Locale.ROOT,
            "  <polyline fill=\"none\" stroke=\"#0284c7\" stroke-width=\"2.5\" "
                + "points=\"%s\"/>\n</svg>\n",
            pts));

    try {
      if (target.getParent() != null) {
        Files.createDirectories(target.getParent());
      }
      Files.writeString(target, svg.toString(), StandardCharsets.UTF_8);
    } catch (IOException ex) {
      throw new GpsException("Failed writing SVG plot: " + target, ex);
    }
  }
}
