package dev.javaprojects.voicecommand;

import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/** CLI entry point supporting offline Vosk microphone capture, interactive text REPL, and demo. */
public final class Main {
  private Main() {}

  /** Dispatches CLI arguments cleanly with exit code {@code 2} on configuration/input failures. */
  public static void main(String[] args) {
    try {
      run(args);
    } catch (VoiceException ex) {
      System.err.println("Error: " + ex.getMessage());
      System.exit(2);
    }
  }

  static void run(String[] args) {
    boolean forceText = false;
    boolean forceMic = false;
    boolean demoMode = false;
    boolean speak = false;
    double minConfidence = 0.60;
    Path modelDir = Path.of("models", "vosk-model-small-en-us-0.15");
    Path notesFile = Path.of(System.getProperty("user.home"), ".voice-command-app", "notes.json");

    for (int index = 0; index < args.length; index++) {
      String arg = args[index];
      switch (arg) {
        case "--help", "-h" -> {
          printUsage();
          return;
        }
        case "--text" -> forceText = true;
        case "--mic" -> forceMic = true;
        case "--demo" -> demoMode = true;
        case "--speak" -> speak = true;
        case "--model" -> modelDir = Path.of(nextArg(args, ++index, "--model"));
        case "--notes" -> notesFile = Path.of(nextArg(args, ++index, "--notes"));
        case "--confidence" -> {
          String raw = nextArg(args, ++index, "--confidence");
          try {
            minConfidence = Double.parseDouble(raw);
          } catch (NumberFormatException ex) {
            throw new VoiceException("Invalid --confidence value: " + raw, ex);
          }
        }
        default -> throw new VoiceException("Unknown option: " + arg);
      }
    }
    if (forceText && forceMic) {
      throw new VoiceException("Choose at most one of --text or --mic");
    }

    if (demoMode) {
      runDemo(minConfidence, speak);
      return;
    }

    final boolean useTextMode;
    if (forceText) {
      useTextMode = true;
    } else if (forceMic) {
      useTextMode = false;
    } else {
      useTextMode = !VoskRecognizer.isHardwareAndModelReady(modelDir);
    }

    Clock clock = Clock.systemDefaultZone();
    NoteStore noteStore = new NoteStore(notesFile, clock);
    final PrintWriter out =
        new PrintWriter(new OutputStreamWriter(System.out, StandardCharsets.UTF_8), true);
    Consumer<String> speechSink = speak ? text -> out.println("[SPEAK] " + text) : null;

    try (TimerService timers = new TimerService(clock);
        Recognizer recognizer =
            useTextMode
                ? new TextInputRecognizer(
                    new InputStreamReader(System.in, StandardCharsets.UTF_8), false)
                : new VoskRecognizer(modelDir)) {
      if (useTextMode && !forceText) {
        out.println(
            "[Notice] Vosk model or microphone unavailable at '"
                + modelDir
                + "'; starting --text mode.");
      }
      out.println("Voice Command Assistant ready. Say or type 'help' or 'stop listening'.");
      CommandRegistry registry =
          new CommandRegistry(
              new CommandParser(), noteStore, timers, clock, minConfidence, speechSink);
      registry.runLoop(recognizer, out, out::println);
    }
  }

  private static void runDemo(double minConfidence, boolean speak) {
    Path tempDir = null;
    try {
      tempDir = Files.createTempDirectory("voice-cmd-demo-");
      Path notesPath = tempDir.resolve("notes.json");
      Clock clock = Clock.systemUTC();
      NoteStore noteStore = new NoteStore(notesPath, clock);
      StringWriter capture = new StringWriter();
      PrintWriter writer = new PrintWriter(capture);
      Consumer<String> speechSink = speak ? text -> writer.println("[SPEAK] " + text) : null;

      String scriptedInput =
          """
          what time is it
          could you please add note Buy coffee beans
          list notes
          set timer five minutes
          turn on disco lights
          stop listening
          """;
      try (TimerService timers =
              new TimerService(
                  clock,
                  (minutes, task) -> task.run());
          Recognizer textRec = new TextInputRecognizer(new StringReader(scriptedInput), true)) {
        CommandRegistry registry =
            new CommandRegistry(
                new CommandParser(), noteStore, timers, clock, minConfidence, speechSink);
        registry.runLoop(textRec, writer, writer::println);
      }
      writer.flush();
      System.out.print(capture);
      System.out.printf(
          Locale.ROOT, "DemoSummary notesPersisted=%d%n", noteStore.listNotes().size());
    } catch (Exception ex) {
      throw new VoiceException("Failed running voice command demo: " + ex.getMessage(), ex);
    } finally {
      deleteDirectoryQuietly(tempDir);
    }
  }

  private static void deleteDirectoryQuietly(Path dir) {
    if (dir == null) {
      return;
    }
    try (var walk = Files.walk(dir)) {
      List<Path> paths = walk.sorted((left, right) -> right.compareTo(left)).toList();
      for (Path p : paths) {
        Files.deleteIfExists(p);
      }
    } catch (Exception ignored) {
      // Best-effort cleanup of temp demo directory.
    }
  }

  private static String nextArg(String[] args, int index, String flag) {
    if (index >= args.length) {
      throw new VoiceException("Missing argument after " + flag);
    }
    return args[index];
  }

  private static void printUsage() {
    System.out.println(
        """
        Usage: java -jar voice-command-app.jar [options]
          --text              Read typed phrases from stdin (default if model/mic missing)
          --mic               Require microphone + offline Vosk model capture
          --model <dir>       Path to extracted Vosk model (default: models/vosk-model-small-en-us-0.15)
          --notes <file>      JSON file path for persisted notes
          --confidence <0..1> Minimum Vosk confidence threshold (default: 0.60)
          --speak             Enable optional text-to-speech console feedback (off by default)
          --demo              Run deterministic scripted text-mode showcase
          -h, --help          Show this help text
        """);
  }
}
