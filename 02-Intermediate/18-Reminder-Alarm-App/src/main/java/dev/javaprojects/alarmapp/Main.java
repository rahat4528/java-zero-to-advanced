package dev.javaprojects.alarmapp;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Console entry point for interactive alarm management and deterministic {@code --demo} check. */
public final class Main {
  private Main() {}

  /** Launches interactive alarm shell, prints usage, or executes {@code --demo}. */
  public static void main(String[] args) {
    try {
      run(args);
    } catch (AlarmException | IOException ex) {
      System.err.println("Error: " + ex.getMessage());
      System.exit(2);
    }
  }

  static void run(String[] args) throws IOException {
    Path storePath = Path.of(System.getProperty("user.home"), ".alarm-app", "alarms.json");
    boolean demo = false;
    boolean silent = false;

    for (int index = 0; index < args.length; index++) {
      String arg = args[index];
      switch (arg) {
        case "--help", "-h" -> {
          printUsage();
          return;
        }
        case "--demo" -> demo = true;
        case "--silent" -> silent = true;
        case "--file" -> {
          if (index + 1 >= args.length) {
            throw new AlarmException("Missing path after --file");
          }
          storePath = Path.of(args[++index]);
        }
        default -> throw new AlarmException("Unknown option: " + arg);
      }
    }

    if (demo) {
      runDemo();
      return;
    }

    Clock clock = Clock.systemDefaultZone();
    ZoneId zone = clock.getZone();
    AlarmStore store = new AlarmStore(storePath);
    AlarmStore.LoadedState loaded = store.load();
    final PrintWriter out =
        new PrintWriter(new OutputStreamWriter(System.out, StandardCharsets.UTF_8), true);

    List<AlarmRule> missed =
        NextFire.findMissedAlarms(loaded.alarms(), loaded.lastActiveAt(), clock.instant(), zone);
    if (!missed.isEmpty()) {
      out.println("Missed alarms while offline (" + missed.size() + "):");
      for (AlarmRule m : missed) {
        out.println("  - " + m.label() + " at " + m.time());
      }
    }

    AudioPlayer audio =
        silent ? new AudioPlayer.NullAudioPlayer() : new AudioPlayer.SoundAudioPlayer();
    try (AlarmScheduler scheduler =
        new AlarmScheduler(
            clock,
            zone,
            audio,
            ringing -> {
              out.println("\n[ALARM RINGING] " + ringing.label() + " (" + ringing.time() + ")");
              out.println("s = snooze, d = dismiss");
              out.flush();
            })) {
      loaded.alarms().forEach(scheduler::addOrUpdate);
      scheduler.start();

      out.println(
          "Alarm CLI ready. Commands: add <HH:mm> <label> [MON,TUE], list, s, d, del <id>, quit");
      BufferedReader reader =
          new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
      String line;
      while ((line = reader.readLine()) != null) {
        String cmd = line.trim();
        if (cmd.isEmpty()) {
          continue;
        }
        if ("quit".equalsIgnoreCase(cmd) || "exit".equalsIgnoreCase(cmd)) {
          break;
        }
        try {
          handleCommand(cmd, scheduler, store, clock, out);
        } catch (AlarmException ex) {
          out.println("Error: " + ex.getMessage());
        }
        out.flush();
      }
      store.save(clock.instant(), scheduler.snapshot());
    }
  }

  private static void handleCommand(
      String cmd, AlarmScheduler scheduler, AlarmStore store, Clock clock, PrintWriter out) {
    if ("s".equalsIgnoreCase(cmd) || "snooze".equalsIgnoreCase(cmd)) {
      Optional<AlarmRule> active = scheduler.activeRinging();
      if (active.isEmpty()) {
        out.println("No alarm is currently ringing.");
        return;
      }
      AlarmRule updated = scheduler.snooze(active.get().id());
      store.save(clock.instant(), scheduler.snapshot());
      out.println(
          "Snoozed '"
              + updated.label()
              + "' for 5 min (snooze "
              + updated.snoozeCount()
              + "/"
              + AlarmRule.MAX_SNOOZES
              + ").");
      return;
    }
    if ("d".equalsIgnoreCase(cmd) || "dismiss".equalsIgnoreCase(cmd)) {
      Optional<AlarmRule> active = scheduler.activeRinging();
      if (active.isEmpty()) {
        out.println("No alarm is currently ringing.");
        return;
      }
      AlarmRule updated = scheduler.dismiss(active.get().id());
      store.save(clock.instant(), scheduler.snapshot());
      out.println("Dismissed '" + updated.label() + "'.");
      return;
    }
    if ("list".equalsIgnoreCase(cmd)) {
      List<AlarmRule> rules = scheduler.snapshot();
      if (rules.isEmpty()) {
        out.println("No alarms configured.");
        return;
      }
      for (AlarmRule rule : rules) {
        out.printf(
            Locale.ROOT,
            "%s | %s | %s | days=%s | enabled=%s%n",
            rule.id(),
            rule.time(),
            rule.label(),
            rule.repeatDays().isEmpty() ? "ONCE" : rule.repeatDays(),
            rule.enabled());
      }
      return;
    }
    if (cmd.toLowerCase(Locale.ROOT).startsWith("del ")) {
      String id = cmd.substring(4).trim();
      out.println("Removed=" + scheduler.remove(id));
      store.save(clock.instant(), scheduler.snapshot());
      return;
    }
    if (cmd.toLowerCase(Locale.ROOT).startsWith("add ")) {
      String[] parts = cmd.split("\\s+", 4);
      if (parts.length < 3) {
        throw new AlarmException("Usage: add <HH:mm> <label> [MON,TUE]");
      }
      LocalTime time = LocalTime.parse(parts[1]);
      String label = parts[2];
      Set<DayOfWeek> days =
          parts.length == 4 ? parseDays(parts[3]) : EnumSet.noneOf(DayOfWeek.class);
      String id = UUID.randomUUID().toString().substring(0, 8);
      AlarmRule created = new AlarmRule(id, label, time, days, true, 0, null);
      scheduler.addOrUpdate(created);
      store.save(clock.instant(), scheduler.snapshot());
      out.println("Added alarm " + id + " at " + time + " (" + label + ")");
      return;
    }
    throw new AlarmException("Unknown command: " + cmd);
  }

  private static Set<DayOfWeek> parseDays(String csv) {
    Set<DayOfWeek> out = EnumSet.noneOf(DayOfWeek.class);
    for (String token : csv.split(",")) {
      String upper = token.trim().toUpperCase(Locale.ROOT);
      switch (upper) {
        case "MON", "MONDAY" -> out.add(DayOfWeek.MONDAY);
        case "TUE", "TUESDAY" -> out.add(DayOfWeek.TUESDAY);
        case "WED", "WEDNESDAY" -> out.add(DayOfWeek.WEDNESDAY);
        case "THU", "THURSDAY" -> out.add(DayOfWeek.THURSDAY);
        case "FRI", "FRIDAY" -> out.add(DayOfWeek.FRIDAY);
        case "SAT", "SATURDAY" -> out.add(DayOfWeek.SATURDAY);
        case "SUN", "SUNDAY" -> out.add(DayOfWeek.SUNDAY);
        default -> throw new AlarmException("Unknown weekday token: " + token);
      }
    }
    return out;
  }

  private static void runDemo() {
    Path tempDir = null;
    try {
      tempDir = Files.createTempDirectory("alarm-demo-");
      Path jsonFile = tempDir.resolve("alarms.json");
      DemoClock clock = new DemoClock(Instant.parse("2026-11-26T08:55:00Z"));
      AlarmStore store = new AlarmStore(jsonFile);
      AlarmRule wake =
          new AlarmRule(
              "a1",
              "Morning Standup",
              LocalTime.of(9, 0),
              EnumSet.of(DayOfWeek.THURSDAY),
              true,
              0,
              null);
      store.save(Instant.parse("2026-11-26T08:00:00Z"), List.of(wake));
      AlarmStore.LoadedState reloaded = store.load();
      byte[] sampleSine = AudioPlayer.SoundAudioPlayer.generateSinePcm(880, 100);

      try (AlarmScheduler scheduler =
          new AlarmScheduler(
              clock,
              ZoneOffset.UTC,
              new AudioPlayer.NullAudioPlayer(),
              ring ->
                  System.out.println(
                      "Triggered: " + ring.label() + " -> s = snooze, d = dismiss"))) {
        scheduler.addOrUpdate(reloaded.alarms().get(0));
        scheduler.start();
        scheduler.awaitParkedState(java.time.Duration.ofSeconds(1));
        clock.advanceSeconds(300L);
        scheduler.signalClockAdvanced();
        Thread.sleep(50L);
        AlarmRule snoozed = scheduler.snooze("a1");
        AlarmRule dismissed = scheduler.dismiss("a1");
        System.out.printf(
            Locale.ROOT,
            "Demo Loaded=%d SinePcmBytes=%d Snoozes=%d DismissedSnoozeReset=%d%n",
            reloaded.alarms().size(),
            sampleSine.length,
            snoozed.snoozeCount(),
            dismissed.snoozeCount());
      }
    } catch (Exception ex) {
      throw new AlarmException("Alarm demo failed: " + ex.getMessage(), ex);
    } finally {
      deleteQuietly(tempDir);
    }
  }

  private static void deleteQuietly(Path dir) {
    if (dir == null) {
      return;
    }
    try (var walk = Files.walk(dir)) {
      List<Path> paths = walk.sorted((left, right) -> right.compareTo(left)).toList();
      for (Path p : paths) {
        Files.deleteIfExists(p);
      }
    } catch (IOException ignored) {
      // Best-effort cleanup of temp demo directory.
    }
  }

  private static void printUsage() {
    System.out.println(
        """
        Usage: java -jar reminder-alarm-app.jar [options]
          --file <path>   JSON storage file (default ~/.alarm-app/alarms.json)
          --silent        Disable SourceDataLine audio output
          --demo          Run deterministic fake-clock & JSON alarm showcase
          -h, --help      Show help
        """);
  }

  /** Minimal mutable clock for deterministic {@code --demo} showcasing. */
  private static final class DemoClock extends Clock {
    private volatile Instant now;

    private DemoClock(Instant initial) {
      this.now = initial;
    }

    void advanceSeconds(long seconds) {
      this.now = this.now.plusSeconds(seconds);
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return now;
    }
  }
}
