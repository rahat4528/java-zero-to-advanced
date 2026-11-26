package dev.javaprojects.notifications;

import java.awt.GraphicsEnvironment;
import java.awt.SystemTray;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalTime;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import javax.swing.SwingUtilities;

/** Entry point launching the Swing Notification App or running {@code --snapshot}. */
public final class Main {
  private Main() {}

  /** Launches desktop UI or prints scheduler/DND verification via {@code --snapshot}. */
  public static void main(String[] args) {
    boolean snapshot = false;
    Path storePath = Path.of("notifications.json");

    for (int i = 0; i < args.length; i++) {
      switch (args[i]) {
        case "--snapshot" -> snapshot = true;
        case "--store" -> {
          if (i + 1 >= args.length) {
            System.err.println("Missing file path after --store");
            System.exit(1);
            return;
          }
          storePath = Path.of(args[++i]);
        }
        case "--help", "-h" -> {
          System.out.println("Usage: notify [--store notifications.json] [--snapshot]");
          return;
        }
        default -> {
          System.err.println("Unknown option: " + args[i]);
          System.exit(1);
          return;
        }
      }
    }

    if (snapshot) {
      runSnapshot();
      return;
    }

    if (GraphicsEnvironment.isHeadless()) {
      System.err.println("Headless environment detected. Pass --snapshot for CLI verification.");
      System.exit(1);
      return;
    }

    NotificationStore store = new NotificationStore(storePath);
    SwingUtilities.invokeLater(
        () -> {
          NotificationFrame frame =
              new NotificationFrame(store, Clock.systemDefaultZone(), true, null);
          frame.startSchedulerTimer();
          frame.setVisible(true);
        });
  }

  private static void runSnapshot() {
    Instant now = Instant.parse("2026-06-15T23:30:00Z");
    DndWindow dnd = new DndWindow(true, LocalTime.of(22, 0), LocalTime.of(7, 0));
    NotificationRule rule =
        new NotificationRule(
            "standup",
            "Daily Standup",
            "Sync team notes",
            ScheduleType.DAILY,
            now,
            0,
            LocalTime.of(9, 0),
            Set.of(),
            "UTC",
            true,
            false);
    NotificationScheduler.EvaluationResult res =
        new NotificationScheduler().pollDue(List.of(rule), now, false, dnd);
    System.out.printf(
        Locale.ROOT,
        "Notifications Snapshot -> SystemTray=%s | DndActiveAt23:30=%s | NextFire=%s%n",
        SystemTray.isSupported(),
        !res.suppressedByDnd().isEmpty(),
        res.updatedRules().get(0).nextFireUtc());
  }
}
