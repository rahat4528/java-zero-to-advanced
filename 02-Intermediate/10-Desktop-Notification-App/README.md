# 10-Desktop-Notification-App

A Java 21 Swing + Jackson JSON notification scheduler featuring one-time and recurring alarms (every N minutes, daily, weekly weekday sets), OS `SystemTray` popups with Swing fallback dialogs, startup missed-alert grouping, midnight-wrapping Do-Not-Disturb windows, pause/resume, and 10-minute snooze.

---

## 1. Overview
**10-Desktop-Notification-App** isolates schedule math, startup missed-alert reconciliation, DND evaluation, and snooze synthesis in pure `NotificationScheduler` and `DndWindow` classes backed by `NotificationStore` (Jackson JSON) and rendered via `NotificationFrame` + `TrayController`.

---

## 2. Problem Statement
Desktop reminder tools often miscompute recurring weekday rollovers, crash on midnight-crossing quiet hours (`22:00`–`07:00`), silently drop missed notifications triggered while the app was closed, or break on Linux/Windows environments lacking system tray support.

---

## 3. Objectives
- Support `ONCE`, `EVERY_N_MINUTES`, `DAILY`, and `WEEKLY` (selected `DayOfWeek` set) notification schedules via pure `NotificationScheduler`.
- Detect missed alerts at startup (`collectMissedAtStartup`) and advance recurring schedules forward without re-firing past bursts.
- Suppress popups inside midnight-crossing `DndWindow` spans and honor global pause and 10-minute snooze triggers.
- Integrate `SystemTray`/`TrayIcon` (`Show Window`, `Pause All`/`Resume All`, `Snooze Last 10 min`, `Quit`) with seamless Swing `JOptionPane` fallback when `SystemTray.isSupported()` is false.

---

## 4. Features
- **Flexible Recurrence Rules (`NotificationRule`)**: Create, edit, enable/disable, or delete one-time, interval, daily, or multi-weekday alerts.
- **System Tray + Fallback Alerts (`TrayController`)**: Displays native tray messages via `TrayIcon.displayMessage` when available and falls back automatically to Swing dialogs otherwise.
- **Midnight-Aware DND Window (`DndWindow`)**: Handles intervals like `22:00` to `07:00` cleanly alongside regular intraday windows.
- **Resilient JSON Persistence (`NotificationStore`)**: Saves rules/DND state as UTF-8 JSON and recovers gracefully from corrupted JSON files via `loadOrRecover()`.

---

## 5. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — immutable records (`NotificationRule`, `DndWindow`, `NotificationState`, `EvaluationResult`), switch expressions.
- **UI & Tray**: JDK Swing & AWT (`JFrame`, `AbstractTableModel`, `javax.swing.Timer`, `java.awt.SystemTray`, `TrayIcon`).
- **JSON Persistence**: Jackson (`com.fasterxml.jackson.databind:jackson-databind:2.23.0`) — required by spec to persist notification definitions and quiet-hours configuration.
- **Packaging & Quality**: `maven-shade-plugin` (`3.6.2`), JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Internet / External Service Required**: No.

---

## 6. Folder Structure
```text
10-Desktop-Notification-App/
├── config/checkstyle.xml
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/java/dev/javaprojects/notifications/
    │   ├── DndWindow.java
    │   ├── Main.java
    │   ├── NotificationException.java
    │   ├── NotificationFrame.java
    │   ├── NotificationRule.java
    │   ├── NotificationScheduler.java
    │   ├── NotificationStore.java
    │   ├── ScheduleType.java
    │   └── TrayController.java
    └── test/java/dev/javaprojects/notifications/
        └── NotificationAppTest.java
```

---

## 7. Prerequisites
- **JDK 21+** (`java` and `javac`)
- Desktop display (`GraphicsEnvironment.isHeadless() == false`) to open the Swing frame or tray icon (`--snapshot` supports headless CLI validation)

---

## 8. Build and Run

### Windows (PowerShell / CMD)
```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp clean verify -Pquality
java -jar target\desktop-notification-app-1.0.0.jar
java -jar target\desktop-notification-app-1.0.0.jar --snapshot
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/desktop-notification-app-1.0.0.jar
java -jar target/desktop-notification-app-1.0.0.jar --snapshot
```

---

## 9. Testing Instructions
```bash
./mvnw -B -ntp clean verify -Pquality
```
JaCoCo line coverage across core scheduling, DND, rule, and JSON store classes (`NotificationFrame`, `TrayController`, and `Main` excluded) is `196/220` lines (`89.1%`; `319/569`, `56.1%` across all non-`Main` classes). Tests verify next-occurrence math for all 4 schedule types, midnight-crossing DND suppression, startup missed-alert detection, fake-clock firing, pause/resume, 10-minute snooze, corrupt JSON recovery, and an EDT `NotificationFrame` UI smoke test.

---

## 10. Demo Evidence
Captured from real invocations of `target\desktop-notification-app-1.0.0.jar`:

```text
> java -jar target\desktop-notification-app-1.0.0.jar --snapshot
Notifications Snapshot -> SystemTray=true | DndActiveAt23:30=true | NextFire=2026-06-16T09:00:00Z

> java -jar target\desktop-notification-app-1.0.0.jar --help
Usage: notify [--store notifications.json] [--snapshot]

> java -jar target\desktop-notification-app-1.0.0.jar --bogus
Unknown option: --bogus
(Exit code: 1)
```

---

## 11. Known Limitations (OS Tray Behavior)
- **Windows**: `TrayIcon.displayMessage` routes through Windows Action Center and respects OS Focus Assist / notification settings; inactive tray icons may collapse into the overflow chevron until pinned by the user.
- **Linux / Wayland**: Modern GNOME/Wayland environments may report `SystemTray.isSupported() == false` without an AppIndicator extension; in that case `TrayController` automatically falls back to an in-app Swing popup dialog.
- **macOS**: AWT `TrayIcon` renders monochrome/template status bar icons and notification banners depend on macOS Notification Center permissions.

---

## 12. Testing Status
- **Built**: Yes (`maven.compiler.release=21` compiled with `JBR-25.0.2`, `-Xlint:all -Werror`, zero warnings; Checkstyle + SpotBugs `-Pquality` passed with 0 findings).
- **Run**: Yes (`--snapshot`, `--help`, `--bogus` CLI checks, and EDT `NotificationFrame` due-alert dispatch smoke test).
- **Tested**: 3 / 3 JUnit 5 tests passed (0 failed, 0 skipped).
- **Unverified**: Interactive OS tray right-click menu clicks and live Windows toast popup rendering in a desktop tray session (verified programmatically via `SystemTray.isSupported()` and `TrayController` fallback sink).
