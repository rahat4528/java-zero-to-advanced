package dev.javaprojects.notifications;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.Timer;
import javax.swing.table.AbstractTableModel;

/**
 * Interactive Swing notification scheduler window supporting one-time and recurring alarms, quiet
 * hours (DND), system-tray minimization with popup fallback, startup missed summaries, and snooze.
 */
public final class NotificationFrame extends JFrame {
  private static final long serialVersionUID = 1L;

  private final transient NotificationStore store;
  private final transient Clock clock;
  private final transient NotificationScheduler scheduler = new NotificationScheduler();
  private final transient TrayController trayController = new TrayController();
  private final transient TrayController.AlertSink alertSink;
  private final transient Timer pollTimer;

  private final RuleTableModel tableModel = new RuleTableModel();
  private final JTable table = new JTable(tableModel);
  private final JCheckBox pauseAllBox = new JCheckBox("Pause All");
  private final JCheckBox dndBox = new JCheckBox("DND Active");
  private final JTextField dndStartField = new JTextField("22:00", 5);
  private final JTextField dndEndField = new JTextField("07:00", 5);
  private final JLabel statusLabel = new JLabel("Ready");

  private transient NotificationStore.NotificationState state;
  private transient NotificationRule lastFired;

  /** Constructs main GUI window with optional headless/test alert sink and tray setup. */
  public NotificationFrame(
      NotificationStore store,
      Clock clock,
      boolean installTray,
      TrayController.AlertSink customSink) {
    super("Desktop Notifications");
    this.store = Objects.requireNonNull(store, "store must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.alertSink =
        customSink != null
            ? customSink
            : (title, msg) -> trayController.displayPopup(this, title, msg);

    setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
    setPreferredSize(new Dimension(940, 520));
    setLayout(new BorderLayout(6, 6));

    buildTopControls();
    buildTable();
    buildActionButtons();

    NotificationStore.LoadRecovery recovery = store.loadOrRecover();
    this.state = recovery.state();
    NotificationScheduler.EvaluationResult startupMissed =
        scheduler.collectMissedAtStartup(
            state.rules(), clock.instant(), state.dndWindow());
    if (!startupMissed.missedNotifications().isEmpty()) {
      this.state =
          new NotificationStore.NotificationState(
              state.globalPaused(), state.dndWindow(), startupMissed.updatedRules());
      store.save(this.state);
    }

    syncUiFromState();
    if (recovery.recoveryWarning() != null) {
      statusLabel.setText("Recovered from corrupt JSON: " + recovery.recoveryWarning());
    } else if (!startupMissed.missedNotifications().isEmpty()) {
      showMissedSummary(startupMissed.missedNotifications());
    }

    if (installTray) {
      boolean active =
          trayController.installIfSupported(
              this::restoreFromTray,
              this::toggleGlobalPause,
              this::snoozeLast10Minutes,
              this::shutdownAndDispose);
      if (active) {
        setDefaultCloseOperation(JFrame.HIDE_ON_CLOSE);
        trayController.updatePauseLabel(state.globalPaused());
      }
    }

    this.pollTimer = new Timer(1000, e -> tickScheduler());
    addWindowListener(
        new WindowAdapter() {
          @Override
          public void windowClosed(WindowEvent e) {
            pollTimer.stop();
            trayController.uninstall();
          }
        });
    pack();
    setLocationRelativeTo(null);
  }

  /** Starts background EDT scheduler polling every 1 second. */
  public void startSchedulerTimer() {
    pollTimer.start();
  }

  /** Executes one scheduler evaluation tick at {@code clock.instant()} cleanly. */
  public void tickScheduler() {
    NotificationScheduler.EvaluationResult result =
        scheduler.pollDue(
            state.rules(), clock.instant(), state.globalPaused(), state.dndWindow());
    boolean changed = !result.toDisplay().isEmpty() || !result.suppressedByDnd().isEmpty();
    if (changed) {
      this.state =
          new NotificationStore.NotificationState(
              state.globalPaused(), state.dndWindow(), result.updatedRules());
      store.save(this.state);
      syncUiFromState();
      for (NotificationRule due : result.toDisplay()) {
        this.lastFired = due;
        String msgText = due.message().isBlank() ? "(Scheduled alert)" : due.message();
        alertSink.notify(due.title(), msgText);
      }
      if (!result.suppressedByDnd().isEmpty()) {
        statusLabel.setText(
            "DND suppressed " + result.suppressedByDnd().size() + " notification(s).");
      }
    }
  }

  /** Returns number of notification rules loaded into the table model. */
  public int ruleCount() {
    return tableModel.getRowCount();
  }

  /** Returns current status footer text. */
  public String statusText() {
    return statusLabel.getText();
  }

  private void buildTopControls() {
    JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 6));
    top.setBorder(BorderFactory.createEmptyBorder(4, 8, 0, 8));

    pauseAllBox.addActionListener(
        e -> {
          this.state =
              new NotificationStore.NotificationState(
                  pauseAllBox.isSelected(), state.dndWindow(), state.rules());
          trayController.updatePauseLabel(state.globalPaused());
          store.save(state);
          statusLabel.setText(state.globalPaused() ? "All alerts paused" : "Alerts active");
        });
    JButton applyDndBtn = new JButton("Apply DND");
    applyDndBtn.addActionListener(e -> applyDndInputs());
    JButton minTrayBtn = new JButton("Hide to Tray");
    minTrayBtn.addActionListener(e -> hideToTrayOrMinimize());

    top.add(pauseAllBox);
    top.add(new JLabel(" | "));
    top.add(dndBox);
    top.add(new JLabel("From (HH:mm):"));
    top.add(dndStartField);
    top.add(new JLabel("To:"));
    top.add(dndEndField);
    top.add(applyDndBtn);
    top.add(minTrayBtn);
    add(top, BorderLayout.NORTH);
  }

  private void buildTable() {
    table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
    table.setRowHeight(24);
    add(new JScrollPane(table), BorderLayout.CENTER);
  }

  private void buildActionButtons() {
    final JPanel south = new JPanel(new BorderLayout(4, 4));
    final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 6));

    JButton addBtn = new JButton("New Alert");
    addBtn.addActionListener(e -> onAddOrEdit(null));
    JButton editBtn = new JButton("Edit Alert");
    editBtn.addActionListener(e -> onEditSelected());
    JButton deleteBtn = new JButton("Delete");
    deleteBtn.addActionListener(e -> onDeleteSelected());
    JButton snoozeBtn = new JButton("Snooze Last 10m");
    snoozeBtn.addActionListener(e -> snoozeLast10Minutes());
    JButton quitBtn = new JButton("Quit");
    quitBtn.addActionListener(e -> shutdownAndDispose());

    buttons.add(addBtn);
    buttons.add(editBtn);
    buttons.add(deleteBtn);
    buttons.add(snoozeBtn);
    buttons.add(quitBtn);

    statusLabel.setBorder(BorderFactory.createEmptyBorder(0, 10, 6, 10));
    south.add(buttons, BorderLayout.NORTH);
    south.add(statusLabel, BorderLayout.SOUTH);
    add(south, BorderLayout.SOUTH);
  }

  private void syncUiFromState() {
    pauseAllBox.setSelected(state.globalPaused());
    dndBox.setSelected(state.dndWindow().enabled());
    dndStartField.setText(state.dndWindow().start().toString());
    dndEndField.setText(state.dndWindow().end().toString());
    tableModel.setRules(state.rules());
    trayController.updatePauseLabel(state.globalPaused());
  }

  private void applyDndInputs() {
    try {
      LocalTime start = LocalTime.parse(dndStartField.getText().trim());
      LocalTime end = LocalTime.parse(dndEndField.getText().trim());
      DndWindow nextDnd = new DndWindow(dndBox.isSelected(), start, end);
      this.state =
          new NotificationStore.NotificationState(
              state.globalPaused(), nextDnd, state.rules());
      store.save(state);
      statusLabel.setText(
          nextDnd.enabled()
              ? "DND set: " + start + " -> " + end
              : "DND disabled");
    } catch (Exception ex) {
      JOptionPane.showMessageDialog(
          this, "Invalid HH:mm time format", "DND Error", JOptionPane.ERROR_MESSAGE);
    }
  }

  private void toggleGlobalPause() {
    this.state =
        new NotificationStore.NotificationState(
            !state.globalPaused(), state.dndWindow(), state.rules());
    store.save(state);
    syncUiFromState();
  }

  private void snoozeLast10Minutes() {
    if (lastFired == null) {
      statusLabel.setText("No recent alert to snooze");
      return;
    }
    NotificationRule snoozed = NotificationScheduler.createSnooze(lastFired, clock.instant());
    List<NotificationRule> updated = new ArrayList<>(state.rules());
    updated.add(snoozed);
    this.state =
        new NotificationStore.NotificationState(
            state.globalPaused(), state.dndWindow(), updated);
    store.save(state);
    syncUiFromState();
    statusLabel.setText("Snoozed '" + lastFired.title() + "' for 10 minutes");
  }

  private void showMissedSummary(List<NotificationRule> missed) {
    StringBuilder sb = new StringBuilder();
    for (NotificationRule r : missed) {
      sb.append(" - ").append(r.title());
      if (!r.message().isBlank()) {
        sb.append(": ").append(r.message());
      }
      sb.append('\n');
    }
    alertSink.notify(missed.size() + " Missed Notification(s)", sb.toString());
    statusLabel.setText("Reported " + missed.size() + " missed alert(s) at startup");
  }

  private void onEditSelected() {
    int row = table.getSelectedRow();
    if (row < 0) {
      return;
    }
    onAddOrEdit(tableModel.ruleAt(row));
  }

  private void onDeleteSelected() {
    int row = table.getSelectedRow();
    if (row < 0) {
      return;
    }
    NotificationRule target = tableModel.ruleAt(row);
    List<NotificationRule> next =
        state.rules().stream().filter(r -> !r.id().equals(target.id())).toList();
    this.state =
        new NotificationStore.NotificationState(state.globalPaused(), state.dndWindow(), next);
    store.save(state);
    syncUiFromState();
  }

  private void onAddOrEdit(NotificationRule existing) {
    boolean editing = existing != null;
    final JTextField titleField = new JTextField(editing ? existing.title() : "", 18);
    final JTextField msgField = new JTextField(editing ? existing.message() : "", 18);
    final JComboBox<ScheduleType> typeBox = new JComboBox<>(ScheduleType.values());
    if (editing) {
      typeBox.setSelectedItem(existing.scheduleType());
    }
    final JTextField dateTimeField =
        new JTextField(LocalDate.now(clock).plusDays(1) + "T09:00", 16);
    final JTextField intervalField =
        new JTextField(
            editing && existing.intervalMinutes() > 0
                ? Integer.toString(existing.intervalMinutes())
                : "15",
            6);
    final JTextField daysField = new JTextField("MON,WED,FRI", 14);
    final JCheckBox enabledCheck = new JCheckBox("Enabled", !editing || existing.enabled());

    JPanel panel = new JPanel(new GridLayout(0, 2, 6, 6));
    panel.add(new JLabel("Title:"));
    panel.add(titleField);
    panel.add(new JLabel("Message:"));
    panel.add(msgField);
    panel.add(new JLabel("Type:"));
    panel.add(typeBox);
    panel.add(new JLabel("Date/Time (YYYY-MM-DDTHH:mm):"));
    panel.add(dateTimeField);
    panel.add(new JLabel("Interval (minutes, EVERY_N):"));
    panel.add(intervalField);
    panel.add(new JLabel("Weekdays (WEEKLY csv):"));
    panel.add(daysField);
    panel.add(new JLabel("Status:"));
    panel.add(enabledCheck);

    int choice =
        JOptionPane.showConfirmDialog(
            this,
            panel,
            editing ? "Edit Notification" : "Create Notification",
            JOptionPane.OK_CANCEL_OPTION);
    if (choice != JOptionPane.OK_OPTION) {
      return;
    }

    try {
      ScheduleType type = (ScheduleType) typeBox.getSelectedItem();
      LocalDateTime ldt = LocalDateTime.parse(dateTimeField.getText().trim());
      ZoneId zone = clock.getZone();
      Instant nextFire = ldt.atZone(zone).toInstant();
      int interval = Integer.parseInt(intervalField.getText().trim());
      Set<DayOfWeek> days = parseDaysCsv(daysField.getText());

      NotificationRule rule =
          new NotificationRule(
              editing ? existing.id() : UUID.randomUUID().toString(),
              titleField.getText(),
              msgField.getText(),
              type,
              nextFire,
              type == ScheduleType.EVERY_N_MINUTES ? interval : 0,
              type == ScheduleType.DAILY || type == ScheduleType.WEEKLY ? ldt.toLocalTime() : null,
              type == ScheduleType.WEEKLY ? days : Set.of(),
              zone.getId(),
              enabledCheck.isSelected(),
              false);
      List<NotificationRule> updated = new ArrayList<>(state.rules());
      if (editing) {
        updated.replaceAll(r -> r.id().equals(existing.id()) ? rule : r);
      } else {
        updated.add(rule);
      }
      this.state =
          new NotificationStore.NotificationState(
              state.globalPaused(), state.dndWindow(), updated);
      store.save(state);
      syncUiFromState();
    } catch (Exception ex) {
      JOptionPane.showMessageDialog(
          this, ex.getMessage(), "Invalid Notification", JOptionPane.ERROR_MESSAGE);
    }
  }

  private void restoreFromTray() {
    setVisible(true);
    setExtendedState(NORMAL);
    toFront();
  }

  private void hideToTrayOrMinimize() {
    if (trayController.isTrayInstalled()) {
      setVisible(false);
    } else {
      setExtendedState(ICONIFIED);
    }
  }

  private void shutdownAndDispose() {
    pollTimer.stop();
    trayController.uninstall();
    dispose();
  }

  private static Set<DayOfWeek> parseDaysCsv(String csv) {
    Set<DayOfWeek> set = EnumSet.noneOf(DayOfWeek.class);
    for (String tok : csv.split(",")) {
      String clean = tok.trim().toUpperCase(Locale.ROOT);
      if (!clean.isEmpty()) {
        set.add(DayOfWeek.valueOf(clean.length() > 3 ? clean : expandShortDay(clean)));
      }
    }
    return set;
  }

  private static String expandShortDay(String abbr) {
    return switch (abbr) {
      case "MON" -> "MONDAY";
      case "TUE" -> "TUESDAY";
      case "WED" -> "WEDNESDAY";
      case "THU" -> "THURSDAY";
      case "FRI" -> "FRIDAY";
      case "SAT" -> "SATURDAY";
      case "SUN" -> "SUNDAY";
      default -> abbr;
    };
  }

  private static final class RuleTableModel extends AbstractTableModel {
    private static final long serialVersionUID = 1L;
    private static final String[] COLS = {"Title", "Schedule", "Next Fire (UTC)", "Enabled"};

    private transient List<NotificationRule> rows = List.of();

    void setRules(List<NotificationRule> rules) {
      this.rows = List.copyOf(rules);
      fireTableDataChanged();
    }

    NotificationRule ruleAt(int row) {
      return rows.get(row);
    }

    @Override
    public int getRowCount() {
      return rows.size();
    }

    @Override
    public int getColumnCount() {
      return COLS.length;
    }

    @Override
    public String getColumnName(int column) {
      return COLS[column];
    }

    @Override
    public Object getValueAt(int rowIndex, int columnIndex) {
      NotificationRule r = rows.get(rowIndex);
      return switch (columnIndex) {
        case 0 -> r.title();
        case 1 -> r.scheduleType().name();
        case 2 -> r.nextFireUtc() == null ? "--" : r.nextFireUtc().toString();
        case 3 -> r.enabled() ? "Yes" : "No";
        default -> "";
      };
    }
  }
}
