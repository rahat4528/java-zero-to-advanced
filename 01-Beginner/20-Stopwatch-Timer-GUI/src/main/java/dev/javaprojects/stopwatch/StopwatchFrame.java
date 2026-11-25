package dev.javaprojects.stopwatch;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Toolkit;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.List;
import java.util.Objects;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingConstants;
import javax.swing.Timer;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;

/**
 * Swing tabbed window providing a 10 ms Stopwatch with lap/best/worst highlighting and a
 * Countdown Timer with presets and one-shot zero alert.
 */
public final class StopwatchFrame extends JFrame {
  private static final long serialVersionUID = 1L;
  private static final String BASE_TITLE = "Stopwatch & Timer GUI";
  private static final Color BEST_BG = new Color(220, 252, 231);
  private static final Color WORST_BG = new Color(254, 226, 226);

  private final transient StopwatchModel stopwatch;
  private final transient CountdownModel countdown;
  private final transient Runnable alertAction;

  private final JLabel stopwatchLabel = new JLabel("00:00:00.00", SwingConstants.CENTER);
  private final DefaultTableModel lapModel =
      new DefaultTableModel(new String[] {"Lap", "Lap Time", "Split Total", "Tag"}, 0) {
        private static final long serialVersionUID = 1L;

        @Override
        public boolean isCellEditable(int row, int column) {
          return false;
        }
      };
  private final JTable lapTable = new JTable(lapModel);

  private final JLabel countdownLabel = new JLabel("00:01:00", SwingConstants.CENTER);
  private final JSpinner hoursSpinner = new JSpinner(new SpinnerNumberModel(0, 0, 99, 1));
  private final JSpinner minsSpinner = new JSpinner(new SpinnerNumberModel(1, 0, 59, 1));
  private final JSpinner secsSpinner = new JSpinner(new SpinnerNumberModel(0, 0, 59, 1));

  private final Timer refreshTimer;
  private final Timer titleFlashTimer;
  private int flashTicksRemaining;

  /** Creates the Swing window backed by the default monotonic {@link System#nanoTime()} source. */
  public StopwatchFrame() {
    this(System::nanoTime, null);
  }

  /** Creates the Swing window with injectable {@link TimeSource} and optional alert hook. */
  public StopwatchFrame(TimeSource timeSource, Runnable customAlertAction) {
    super(BASE_TITLE);
    Objects.requireNonNull(timeSource, "timeSource must not be null");
    this.stopwatch = new StopwatchModel(timeSource);
    this.countdown = new CountdownModel(timeSource);
    this.alertAction = customAlertAction != null ? customAlertAction : this::triggerDefaultAlert;

    setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);

    JTabbedPane tabs = new JTabbedPane();
    tabs.addTab("Stopwatch", buildStopwatchTab());
    tabs.addTab("Countdown", buildCountdownTab());
    setContentPane(tabs);

    refreshTimer = new Timer(16, e -> refreshDisplay());
    titleFlashTimer =
        new Timer(
            350,
            e -> {
              if (flashTicksRemaining <= 0) {
                setTitle(BASE_TITLE);
                ((Timer) e.getSource()).stop();
                return;
              }
              setTitle(flashTicksRemaining % 2 == 1 ? "TIME'S UP! - " + BASE_TITLE : BASE_TITLE);
              flashTicksRemaining--;
            });

    addWindowListener(
        new WindowAdapter() {
          @Override
          public void windowClosing(WindowEvent e) {
            stopTimers();
          }

          @Override
          public void windowClosed(WindowEvent e) {
            stopTimers();
          }
        });

    refreshDisplay();
    pack();
    setSize(560, 440);
    setLocationRelativeTo(null);
  }

  /** Starts the UI display refresh timer (display only; models read {@link TimeSource}). */
  public void startUiTimer() {
    if (!refreshTimer.isRunning()) {
      refreshTimer.start();
    }
  }

  /** Refreshes displayed stopwatch and countdown labels and fires one-shot zero alert if due. */
  public void refreshDisplay() {
    stopwatchLabel.setText(stopwatch.formatElapsedCentiseconds());
    countdownLabel.setText(countdown.formatRemainingSeconds());
    if (countdown.checkAndConsumeZeroAlert()) {
      alertAction.run();
    }
  }

  /** Returns the underlying stopwatch model. */
  public StopwatchModel stopwatchModel() {
    return stopwatch;
  }

  /** Returns the underlying countdown model. */
  public CountdownModel countdownModel() {
    return countdown;
  }

  /** Returns the rendered stopwatch display string. */
  public String stopwatchText() {
    return stopwatchLabel.getText();
  }

  /** Returns the rendered countdown display string. */
  public String countdownText() {
    return countdownLabel.getText();
  }

  private JPanel buildStopwatchTab() {
    JPanel panel = new JPanel(new BorderLayout(10, 10));
    panel.setBorder(BorderFactory.createEmptyBorder(16, 18, 16, 18));

    stopwatchLabel.setFont(new Font(Font.MONOSPACED, Font.BOLD, 42));
    panel.add(stopwatchLabel, BorderLayout.NORTH);

    configureLapTableRenderer();
    panel.add(new JScrollPane(lapTable), BorderLayout.CENTER);

    final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.CENTER, 10, 4));
    JButton startBtn = new JButton("Start");
    JButton stopBtn = new JButton("Stop");
    JButton lapBtn = new JButton("Lap");
    final JButton resetBtn = new JButton("Reset");

    startBtn.addActionListener(
        e -> {
          stopwatch.start();
          refreshDisplay();
        });
    stopBtn.addActionListener(
        e -> {
          stopwatch.stop();
          refreshDisplay();
        });
    lapBtn.addActionListener(
        e -> {
          if (stopwatch.isRunning()) {
            stopwatch.lap();
            reloadLapTable();
          }
        });
    resetBtn.addActionListener(
        e -> {
          stopwatch.reset();
          reloadLapTable();
          refreshDisplay();
        });

    buttons.add(startBtn);
    buttons.add(stopBtn);
    buttons.add(lapBtn);
    buttons.add(resetBtn);
    panel.add(buttons, BorderLayout.SOUTH);
    return panel;
  }

  private JPanel buildCountdownTab() {
    JPanel panel = new JPanel(new BorderLayout(12, 12));
    panel.setBorder(BorderFactory.createEmptyBorder(18, 20, 18, 20));

    countdownLabel.setFont(new Font(Font.MONOSPACED, Font.BOLD, 46));
    panel.add(countdownLabel, BorderLayout.NORTH);

    final JPanel center = new JPanel(new BorderLayout(8, 8));
    JPanel spinnerRow = new JPanel(new FlowLayout(FlowLayout.CENTER, 8, 4));
    spinnerRow.add(new JLabel("Hours:"));
    spinnerRow.add(hoursSpinner);
    spinnerRow.add(new JLabel("Min:"));
    spinnerRow.add(minsSpinner);
    spinnerRow.add(new JLabel("Sec:"));
    spinnerRow.add(secsSpinner);

    JButton applyBtn = new JButton("Set");
    applyBtn.addActionListener(e -> applySpinnerDuration());
    spinnerRow.add(applyBtn);

    final JPanel presetsRow = new JPanel(new FlowLayout(FlowLayout.CENTER, 8, 4));
    JButton p1 = new JButton("1 min");
    JButton p5 = new JButton("5 min");
    JButton p10 = new JButton("10 min");
    p1.addActionListener(e -> applyPreset(1));
    p5.addActionListener(e -> applyPreset(5));
    p10.addActionListener(e -> applyPreset(10));
    presetsRow.add(new JLabel("Presets:"));
    presetsRow.add(p1);
    presetsRow.add(p5);
    presetsRow.add(p10);

    center.add(spinnerRow, BorderLayout.NORTH);
    center.add(presetsRow, BorderLayout.CENTER);
    panel.add(center, BorderLayout.CENTER);

    final JPanel controls = new JPanel(new FlowLayout(FlowLayout.CENTER, 10, 4));
    JButton startBtn = new JButton("Start");
    JButton pauseBtn = new JButton("Pause");
    JButton resetBtn = new JButton("Reset");

    startBtn.addActionListener(
        e -> {
          if (!countdown.isRunning() && countdown.remainingNanos() == 0L) {
            applySpinnerDuration();
          }
          countdown.start();
          refreshDisplay();
        });
    pauseBtn.addActionListener(
        e -> {
          countdown.pause();
          refreshDisplay();
        });
    resetBtn.addActionListener(
        e -> {
          countdown.reset();
          setTitle(BASE_TITLE);
          refreshDisplay();
        });

    controls.add(startBtn);
    controls.add(pauseBtn);
    controls.add(resetBtn);
    panel.add(controls, BorderLayout.SOUTH);
    return panel;
  }

  private void applyPreset(int minutes) {
    hoursSpinner.setValue(0);
    minsSpinner.setValue(minutes);
    secsSpinner.setValue(0);
    countdown.setDuration(0, minutes, 0);
    setTitle(BASE_TITLE);
    refreshDisplay();
  }

  private void applySpinnerDuration() {
    int h = ((Number) hoursSpinner.getValue()).intValue();
    int m = ((Number) minsSpinner.getValue()).intValue();
    int s = ((Number) secsSpinner.getValue()).intValue();
    try {
      countdown.setDuration(h, m, s);
      setTitle(BASE_TITLE);
      refreshDisplay();
    } catch (IllegalArgumentException ex) {
      JOptionPane.showMessageDialog(
          this, ex.getMessage(), "Invalid Duration", JOptionPane.WARNING_MESSAGE);
    }
  }

  private void reloadLapTable() {
    lapModel.setRowCount(0);
    List<StopwatchModel.LapRecord> laps = stopwatch.laps();
    int best = stopwatch.bestLapNumber();
    int worst = stopwatch.worstLapNumber();
    for (int i = laps.size() - 1; i >= 0; i--) {
      StopwatchModel.LapRecord lap = laps.get(i);
      String tag = "";
      if (lap.number() == best) {
        tag = "BEST";
      } else if (lap.number() == worst) {
        tag = "WORST";
      }
      lapModel.addRow(
          new Object[] {
            lap.number(),
            StopwatchModel.formatCentiseconds(lap.lapNanos()),
            StopwatchModel.formatCentiseconds(lap.splitTotalNanos()),
            tag
          });
    }
  }

  private void configureLapTableRenderer() {
    DefaultTableCellRenderer renderer =
        new DefaultTableCellRenderer() {
          private static final long serialVersionUID = 1L;

          @Override
          public Component getTableCellRendererComponent(
              JTable table,
              Object value,
              boolean isSelected,
              boolean hasFocus,
              int row,
              int column) {
            Component comp =
                super.getTableCellRendererComponent(
                    table, value, isSelected, hasFocus, row, column);
            if (!isSelected) {
              Object tagObj = table.getValueAt(row, 3);
              String tag = tagObj == null ? "" : tagObj.toString();
              if ("BEST".equals(tag)) {
                comp.setBackground(BEST_BG);
              } else if ("WORST".equals(tag)) {
                comp.setBackground(WORST_BG);
              } else {
                comp.setBackground(Color.WHITE);
              }
            }
            return comp;
          }
        };
    for (int col = 0; col < lapTable.getColumnCount(); col++) {
      lapTable.getColumnModel().getColumn(col).setCellRenderer(renderer);
    }
  }

  private void triggerDefaultAlert() {
    Toolkit.getDefaultToolkit().beep();
    flashTicksRemaining = 6;
    if (!titleFlashTimer.isRunning()) {
      titleFlashTimer.start();
    }
  }

  private void stopTimers() {
    refreshTimer.stop();
    titleFlashTimer.stop();
  }
}
