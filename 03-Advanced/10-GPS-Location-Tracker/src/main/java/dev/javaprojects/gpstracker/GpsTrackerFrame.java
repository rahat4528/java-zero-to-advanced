package dev.javaprojects.gpstracker;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.geom.Path2D;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;

/** Swing live GPS track plotter, NMEA 1x/10x replay monitor, and geofence event console. */
public final class GpsTrackerFrame extends JFrame {
  private static final long serialVersionUID = 1L;

  private final transient NmeaParser parser = new NmeaParser();
  private final transient List<GpsFix> fixes = new ArrayList<>();
  private final transient List<GeofenceMonitor.Geofence> geofences =
      List.of(
          new GeofenceMonitor.Geofence("Central Hub", 51.5040, -0.1195, 220.0),
          new GeofenceMonitor.Geofence("North Relay", 51.5160, -0.1200, 260.0));
  private transient GeofenceMonitor geofenceMonitor = new GeofenceMonitor(geofences);
  private final AtomicBoolean streaming = new AtomicBoolean(false);
  private transient Thread workerThread;

  private final TrackPlotPanel plotPanel = new TrackPlotPanel(fixes, geofences);
  private final JComboBox<String> sourceBox =
      new JComboBox<>(new String[] {"Simulator", "File NMEA..."});
  private final JComboBox<String> speedBox =
      new JComboBox<>(new String[] {"Instant", "10x Replay", "1x Replay"});
  private final JLabel telemetryLabel = new JLabel("Fixes: 0 | Distance: 0.0 m | Climb: 0.0 m");
  private final JTextArea eventLog = new JTextArea(6, 60);

  /** Builds the Swing GPS tracking window and initializes cleanup hooks cleanly. */
  public GpsTrackerFrame() {
    super("10-GPS-Location-Tracker");
    setDefaultCloseOperation(DISPOSE_ON_CLOSE);
    setSize(960, 680);
    setLocationRelativeTo(null);

    JPanel toolbar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
    JButton startBtn = new JButton("Start Stream");
    JButton stopBtn = new JButton("Stop");
    JButton gpxBtn = new JButton("Export GPX");
    JButton svgBtn = new JButton("Export SVG");

    startBtn.addActionListener(e -> startPlayback());
    stopBtn.addActionListener(e -> stopPlayback());
    gpxBtn.addActionListener(e -> exportGpxDialog());
    svgBtn.addActionListener(e -> exportSvgDialog());

    toolbar.add(new JLabel("Source:"));
    toolbar.add(sourceBox);
    toolbar.add(new JLabel("Speed:"));
    toolbar.add(speedBox);
    toolbar.add(startBtn);
    toolbar.add(stopBtn);
    toolbar.add(gpxBtn);
    toolbar.add(svgBtn);

    telemetryLabel.setBorder(BorderFactory.createEmptyBorder(4, 10, 4, 10));
    eventLog.setEditable(false);

    JPanel north = new JPanel(new BorderLayout());
    north.add(toolbar, BorderLayout.NORTH);
    north.add(telemetryLabel, BorderLayout.SOUTH);

    setLayout(new BorderLayout(6, 6));
    add(north, BorderLayout.NORTH);
    add(plotPanel, BorderLayout.CENTER);
    add(new JScrollPane(eventLog), BorderLayout.SOUTH);

    addWindowListener(
        new WindowAdapter() {
          @Override
          public void windowClosed(WindowEvent e) {
            stopPlayback();
          }
        });
  }

  private void startPlayback() {
    stopPlayback();
    fixes.clear();
    geofenceMonitor = new GeofenceMonitor(geofences);
    eventLog.setText("");

    long delayMs =
        switch (String.valueOf(speedBox.getSelectedItem())) {
          case "1x Replay" -> 300L;
          case "10x Replay" -> 30L;
          default -> 0L;
        };

    PositionSource source;
    try {
      if ("File NMEA...".equals(sourceBox.getSelectedItem())) {
        JFileChooser chooser = new JFileChooser();
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
          return;
        }
        source = new PositionSources.FilePositionSource(chooser.getSelectedFile().toPath(), delayMs);
      } else {
        source = new PositionSources.SimulatedPositionSource(30, delayMs);
      }
    } catch (IOException ex) {
      JOptionPane.showMessageDialog(this, ex.getMessage(), "Source Error", JOptionPane.ERROR_MESSAGE);
      return;
    }

    streaming.set(true);
    workerThread =
        new Thread(
            () -> {
              try (PositionSource src = source) {
                Optional<String> line;
                while (streaming.get() && (line = src.nextSentence()).isPresent()) {
                  GpsFix fix = parser.parseLine(line.get());
                  if (fix != null) {
                    List<GeofenceMonitor.GeofenceEvent> events = geofenceMonitor.evaluate(fix);
                    SwingUtilities.invokeLater(() -> appendFixUi(fix, events));
                  }
                }
              } catch (IOException ex) {
                SwingUtilities.invokeLater(() -> eventLog.append("Stream error: " + ex.getMessage()));
              } finally {
                streaming.set(false);
              }
            },
            "gps-replay-worker");
    workerThread.setDaemon(true);
    workerThread.start();
  }

  private void stopPlayback() {
    streaming.set(false);
    if (workerThread != null) {
      workerThread.interrupt();
    }
  }

  private void appendFixUi(GpsFix fix, List<GeofenceMonitor.GeofenceEvent> events) {
    fixes.add(fix);
    TrackAnalytics.TrackSummary summary = TrackAnalytics.summarize(fixes);
    telemetryLabel.setText(
        String.format(
            Locale.ROOT,
            "Fixes: %d | Lat: %.5f Lon: %.5f | Distance: %.1f m | Smoothed Climb: %.1f m | "
                + "Moving: %ds Stationary: %ds",
            summary.pointCount(),
            fix.latitudeDeg(),
            fix.longitudeDeg(),
            summary.totalDistanceMeters(),
            summary.smoothedElevationGainMeters(),
            summary.movingSeconds(),
            summary.stationarySeconds()));
    for (GeofenceMonitor.GeofenceEvent ev : events) {
      eventLog.append(
          String.format(
              Locale.ROOT,
              "[%s] Geofence %s: %s (dist=%.1f m)%n",
              ev.timestamp(),
              ev.transition(),
              ev.geofenceName(),
              ev.distanceMeters()));
    }
    plotPanel.repaint();
  }

  private void exportGpxDialog() {
    if (fixes.isEmpty()) {
      return;
    }
    JFileChooser chooser = new JFileChooser();
    chooser.setSelectedFile(new java.io.File("track.gpx"));
    if (chooser.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
      Path target = chooser.getSelectedFile().toPath();
      TrackExporter.exportGpx("Recorded Track", List.copyOf(fixes), target);
    }
  }

  private void exportSvgDialog() {
    if (fixes.isEmpty()) {
      return;
    }
    JFileChooser chooser = new JFileChooser();
    chooser.setSelectedFile(new java.io.File("track.svg"));
    if (chooser.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
      TrackExporter.exportSvg(List.copyOf(fixes), geofences, 800, 500,
          chooser.getSelectedFile().toPath());
    }
  }

  /** Equirectangular Java2D trajectory and circular geofence canvas. */
  private static final class TrackPlotPanel extends JPanel {
    private static final long serialVersionUID = 1L;
    private final transient List<GpsFix> fixes;
    private final transient List<GeofenceMonitor.Geofence> geofences;

    TrackPlotPanel(List<GpsFix> fixes, List<GeofenceMonitor.Geofence> geofences) {
      this.fixes = fixes;
      this.geofences = geofences;
      setPreferredSize(new Dimension(900, 420));
      setBackground(Color.WHITE);
    }

    @Override
    protected void paintComponent(Graphics g) {
      super.paintComponent(g);
      if (fixes.isEmpty()) {
        return;
      }
      Graphics2D g2 = (Graphics2D) g;
      g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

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
      double cosLat = Math.max(0.2, Math.cos(Math.toRadians((minLat + maxLat) / 2.0)));
      double spanX = Math.max(1e-5, (maxLon - minLon) * cosLat);
      double spanY = Math.max(1e-5, maxLat - minLat);
      int pad = 32;
      double scale =
          Math.min((getWidth() - 2.0 * pad) / spanX, (getHeight() - 2.0 * pad) / spanY);

      g2.setColor(new Color(234, 88, 12));
      for (GeofenceMonitor.Geofence fence : geofences) {
        int cx = (int) Math.round(pad + (fence.centerLon() - minLon) * cosLat * scale);
        int cy = (int) Math.round(getHeight() - pad - (fence.centerLat() - minLat) * scale);
        int r = Math.max(8, (int) Math.round((fence.radiusMeters() / 111_320.0) * scale));
        g2.drawOval(cx - r, cy - r, r * 2, r * 2);
      }

      Path2D.Double path = new Path2D.Double();
      for (int i = 0; i < fixes.size(); i++) {
        GpsFix f = fixes.get(i);
        double px = pad + (f.longitudeDeg() - minLon) * cosLat * scale;
        double py = getHeight() - pad - (f.latitudeDeg() - minLat) * scale;
        if (i == 0) {
          path.moveTo(px, py);
        } else {
          path.lineTo(px, py);
        }
      }
      g2.setColor(new Color(2, 132, 199));
      g2.setStroke(new BasicStroke(2.5f));
      g2.draw(path);
    }
  }
}
