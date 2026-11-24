package dev.javaprojects.digitalclock;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Objects;
import javax.swing.BorderFactory;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JToggleButton;
import javax.swing.SwingConstants;
import javax.swing.Timer;

/** Swing main window displaying a live digital clock synchronized to whole-second boundaries. */
public final class ClockFrame extends JFrame {
  private static final long serialVersionUID = 1L;
  private static final System.Logger LOGGER = System.getLogger(ClockFrame.class.getName());

  private final transient Clock clock;
  private final transient Settings settings;
  private final JPanel rootPanel;
  private final JPanel controlsPanel;
  private final JLabel timeLabel;
  private final JLabel dateLabel;
  private final JToggleButton formatToggle;
  private final JComboBox<String> zoneCombo;
  private final JToggleButton themeToggle;
  private final JCheckBox alwaysOnTopCheck;
  private final Timer tickTimer;
  private transient ClockOptions currentOptions;

  /** Creates the clock window using the given clock and injectable settings path. */
  public ClockFrame(Clock clock, Path settingsPath) {
    super("Digital Clock UI");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.settings =
        new Settings(Objects.requireNonNull(settingsPath, "settingsPath must not be null"));
    this.currentOptions = settings.load();

    setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);

    rootPanel = new JPanel(new BorderLayout(12, 12));
    rootPanel.setBorder(BorderFactory.createEmptyBorder(20, 24, 16, 24));

    timeLabel = new JLabel("", SwingConstants.CENTER);
    timeLabel.setFont(new Font(Font.MONOSPACED, Font.BOLD, 54));

    dateLabel = new JLabel("", SwingConstants.CENTER);
    dateLabel.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 18));

    JPanel displayPanel = new JPanel(new BorderLayout(4, 6));
    displayPanel.setOpaque(false);
    displayPanel.add(timeLabel, BorderLayout.CENTER);
    displayPanel.add(dateLabel, BorderLayout.SOUTH);

    controlsPanel = new JPanel(new FlowLayout(FlowLayout.CENTER, 10, 4));
    formatToggle = new JToggleButton();
    zoneCombo = new JComboBox<>(ClockOptions.SUPPORTED_ZONES.toArray(String[]::new));
    themeToggle = new JToggleButton();
    alwaysOnTopCheck = new JCheckBox("Always on top");

    controlsPanel.add(formatToggle);
    controlsPanel.add(zoneCombo);
    controlsPanel.add(themeToggle);
    controlsPanel.add(alwaysOnTopCheck);

    rootPanel.add(displayPanel, BorderLayout.CENTER);
    rootPanel.add(controlsPanel, BorderLayout.SOUTH);
    setContentPane(rootPanel);

    syncControlsFromOptions();
    applyTheme();
    setAlwaysOnTop(currentOptions.alwaysOnTop());
    refreshClockText();

    int initialDelay = ClockFormatter.millisUntilNextSecond(clock.instant());
    tickTimer = new Timer(initialDelay, e -> onTick());
    tickTimer.setRepeats(true);

    wireListeners();
    pack();
    setMinimumSize(getSize());
    setLocationRelativeTo(null);
  }

  /** Starts the second-boundary Swing timer. */
  public void startClock() {
    if (!tickTimer.isRunning()) {
      tickTimer.setInitialDelay(ClockFormatter.millisUntilNextSecond(clock.instant()));
      tickTimer.start();
    }
  }

  /** Triggers an immediate clock refresh tick (useful for deterministic UI tests). */
  public void refreshTick() {
    onTick();
  }

  /** Returns the currently displayed time text. */
  public String displayedTime() {
    return timeLabel.getText();
  }

  /** Returns the currently displayed date text. */
  public String displayedDate() {
    return dateLabel.getText();
  }

  /** Returns the initial timer delay configured for aligning to the next full second. */
  public int initialTimerDelayMillis() {
    return tickTimer.getInitialDelay();
  }

  private void onTick() {
    Instant now = clock.instant();
    refreshClockText(now);
    int nextDelay = ClockFormatter.millisUntilNextSecond(now);
    if (tickTimer.getDelay() != nextDelay) {
      tickTimer.setDelay(nextDelay);
    }
  }

  private void refreshClockText() {
    refreshClockText(clock.instant());
  }

  private void refreshClockText(Instant now) {
    ZoneId zone = ClockFormatter.resolveZone(currentOptions.zoneKey(), clock.getZone());
    timeLabel.setText(ClockFormatter.formatTime(now, zone, currentOptions.use24Hour()));
    dateLabel.setText(ClockFormatter.formatDate(now, zone));
  }

  private void syncControlsFromOptions() {
    formatToggle.setSelected(currentOptions.use24Hour());
    formatToggle.setText(currentOptions.use24Hour() ? "24h" : "12h");
    zoneCombo.setSelectedItem(currentOptions.zoneKey());
    themeToggle.setSelected(currentOptions.darkTheme());
    themeToggle.setText(currentOptions.darkTheme() ? "Dark Theme" : "Light Theme");
    alwaysOnTopCheck.setSelected(currentOptions.alwaysOnTop());
  }

  private void applyTheme() {
    boolean dark = currentOptions.darkTheme();
    Color bg = dark ? new Color(24, 26, 32) : new Color(248, 250, 252);
    Color fg = dark ? new Color(238, 242, 246) : new Color(20, 24, 31);
    rootPanel.setBackground(bg);
    controlsPanel.setBackground(bg);
    timeLabel.setForeground(fg);
    dateLabel.setForeground(dark ? new Color(165, 177, 194) : new Color(75, 85, 99));
    alwaysOnTopCheck.setBackground(bg);
    alwaysOnTopCheck.setForeground(fg);
  }

  private void wireListeners() {
    formatToggle.addActionListener(
        e -> {
          boolean use24h = formatToggle.isSelected();
          formatToggle.setText(use24h ? "24h" : "12h");
          updateOptions(
              new ClockOptions(
                  use24h,
                  currentOptions.zoneKey(),
                  currentOptions.darkTheme(),
                  currentOptions.alwaysOnTop()));
        });
    zoneCombo.addActionListener(
        e -> {
          Object selected = zoneCombo.getSelectedItem();
          String zone = selected == null ? "Local" : selected.toString();
          updateOptions(
              new ClockOptions(
                  currentOptions.use24Hour(),
                  zone,
                  currentOptions.darkTheme(),
                  currentOptions.alwaysOnTop()));
        });
    themeToggle.addActionListener(
        e -> {
          boolean dark = themeToggle.isSelected();
          themeToggle.setText(dark ? "Dark Theme" : "Light Theme");
          updateOptions(
              new ClockOptions(
                  currentOptions.use24Hour(),
                  currentOptions.zoneKey(),
                  dark,
                  currentOptions.alwaysOnTop()));
        });
    alwaysOnTopCheck.addActionListener(
        e -> {
          boolean onTop = alwaysOnTopCheck.isSelected();
          setAlwaysOnTop(onTop);
          updateOptions(
              new ClockOptions(
                  currentOptions.use24Hour(),
                  currentOptions.zoneKey(),
                  currentOptions.darkTheme(),
                  onTop));
        });
    addWindowListener(
        new WindowAdapter() {
          @Override
          public void windowClosing(WindowEvent e) {
            tickTimer.stop();
          }

          @Override
          public void windowClosed(WindowEvent e) {
            tickTimer.stop();
          }
        });
  }

  private void updateOptions(ClockOptions updated) {
    this.currentOptions = updated;
    applyTheme();
    refreshClockText();
    try {
      settings.save(updated);
    } catch (IOException ex) {
      LOGGER.log(System.Logger.Level.WARNING, "Failed to persist clock settings", ex);
    }
  }
}
