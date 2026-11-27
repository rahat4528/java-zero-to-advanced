package dev.javaprojects.voicecommand;

import java.io.PrintWriter;
import java.time.Clock;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Dispatches parsed voice/text commands against {@link NoteStore}, {@link TimerService}, and
 * {@link Clock} while enforcing minimum speech-confidence thresholds.
 */
public final class CommandRegistry {
  /** Immutable response produced for a single recognizer utterance. */
  public record ExecutionResult(String response, boolean shouldStop, boolean executed) {}

  private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");
  private static final DateTimeFormatter DATE_FMT =
      DateTimeFormatter.ofPattern("yyyy-MM-dd (EEEE)", Locale.ROOT);

  private final CommandParser parser;
  private final NoteStore noteStore;
  private final TimerService timerService;
  private final Clock clock;
  private final double minConfidence;
  private final Consumer<String> speechSink;

  /** Constructs a command dispatcher with explicit confidence threshold and optional TTS sink. */
  public CommandRegistry(
      CommandParser parser,
      NoteStore noteStore,
      TimerService timerService,
      Clock clock,
      double minConfidence,
      Consumer<String> speechSink) {
    this.parser = Objects.requireNonNull(parser, "parser");
    this.noteStore = Objects.requireNonNull(noteStore, "noteStore");
    this.timerService = Objects.requireNonNull(timerService, "timerService");
    this.clock = Objects.requireNonNull(clock, "clock");
    if (minConfidence < 0.0 || minConfidence > 1.0) {
      throw new VoiceException("minConfidence must be in [0.0, 1.0]: " + minConfidence);
    }
    this.minConfidence = minConfidence;
    this.speechSink = speechSink;
  }

  /** Evaluates one recognizer result, enforces confidence, executes its intent, and replies. */
  public ExecutionResult handle(
      Recognizer.RecognitionResult input, Consumer<String> timerNotificationSink) {
    Objects.requireNonNull(input, "input");
    Objects.requireNonNull(timerNotificationSink, "timerNotificationSink");
    if (input.endOfStream()) {
      return new ExecutionResult("Input closed.", true, false);
    }
    if (input.confidence() < minConfidence) {
      String msg =
          String.format(
              Locale.ROOT,
              "Low confidence (%.2f < %.2f): please repeat clearly.",
              input.confidence(),
              minConfidence);
      speakIfEnabled(msg);
      return new ExecutionResult(msg, false, false);
    }

    final CommandParser.ParsedCommand parsed = parser.parse(input.text());
    ExecutionResult result =
        switch (parsed.intent()) {
          case TIME -> {
            String time = TIME_FMT.format(ZonedDateTime.now(clock));
            yield new ExecutionResult("Current time: " + time, false, true);
          }
          case DATE -> {
            String date = DATE_FMT.format(ZonedDateTime.now(clock));
            yield new ExecutionResult("Today's date: " + date, false, true);
          }
          case ADD_NOTE -> {
            NoteStore.NoteEntry saved = noteStore.addNote(parsed.textArgument());
            yield new ExecutionResult(
                "Added note #" + saved.id() + ": " + saved.text(), false, true);
          }
          case LIST_NOTES -> {
            List<NoteStore.NoteEntry> notes = noteStore.listNotes();
            yield new ExecutionResult(formatNotes(notes, false), false, true);
          }
          case OPEN_NOTES -> {
            List<NoteStore.NoteEntry> notes = noteStore.listNotes();
            yield new ExecutionResult(formatNotes(notes, true), false, true);
          }
          case SET_TIMER -> {
            TimerService.ScheduledTimer timer =
                timerService.startTimer(
                    parsed.minutes(),
                    completed ->
                        timerNotificationSink.accept(
                            "[TIMER] #"
                                + completed.id()
                                + " ("
                                + completed.minutes()
                                + " min) completed!"));
            yield new ExecutionResult(
                "Timer #" + timer.id() + " set for " + parsed.minutes() + " minute(s).",
                false,
                true);
          }
          case HELP -> new ExecutionResult(helpText(), false, true);
          case STOP_LISTENING -> new ExecutionResult("Stopping listener. Goodbye!", true, true);
          case UNKNOWN ->
              new ExecutionResult(
                  "I didn't understand \"" + input.text().trim() + "\". Say 'help' for commands.",
                  false,
                  false);
        };
    speakIfEnabled(result.response());
    return result;
  }

  /** Runs a blocking command loop until {@code stop listening} or end-of-stream. */
  public void runLoop(
      Recognizer recognizer, PrintWriter out, Consumer<String> timerNotificationSink) {
    Objects.requireNonNull(recognizer, "recognizer");
    Objects.requireNonNull(out, "out");
    while (true) {
      Recognizer.RecognitionResult recognition = recognizer.nextCommand();
      if (recognition.endOfStream()) {
        break;
      }
      if (recognition.text() == null || recognition.text().isBlank()) {
        continue;
      }
      ExecutionResult outcome = handle(recognition, timerNotificationSink);
      out.println(outcome.response());
      out.flush();
      if (outcome.shouldStop()) {
        break;
      }
    }
  }

  private void speakIfEnabled(String text) {
    if (speechSink != null) {
      speechSink.accept(text);
    }
  }

  private String formatNotes(List<NoteStore.NoteEntry> notes, boolean includePath) {
    final StringBuilder sb = new StringBuilder();
    if (includePath) {
      sb.append("Notes file: ").append(noteStore.storageFile()).append('\n');
    }
    if (notes.isEmpty()) {
      sb.append("No saved notes.");
      return sb.toString();
    }
    sb.append("Saved notes (").append(notes.size()).append("):");
    for (NoteStore.NoteEntry note : notes) {
      sb.append('\n')
          .append('#')
          .append(note.id())
          .append(" [")
          .append(note.createdAt())
          .append("] ")
          .append(note.text());
    }
    return sb.toString();
  }

  /** Returns concise human-readable list of supported voice/text commands. */
  public static String helpText() {
    return
        """
        Supported commands:
          what time is it
          what is the date
          add note <text>
          list notes
          open notes
          set timer <n> minutes (supports digits or words like 'five')
          help
          stop listening
        """.stripTrailing();
  }
}
