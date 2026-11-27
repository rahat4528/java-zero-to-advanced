package dev.javaprojects.voicecommand;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class VoiceCommandTest {
  private record PhraseCase(
      String phrase, CommandParser.Intent intent, String expectedArg, Integer expectedMinutes) {}

  private static final Clock FIXED_CLOCK =
      Clock.fixed(Instant.parse("2026-11-26T09:15:30Z"), ZoneOffset.UTC);

  @Test
  void parserHandlesThirtyPlusPhrasesAndVariantsCorrectly() {
    CommandParser parser = new CommandParser();
    List<PhraseCase> cases =
        List.of(
            new PhraseCase("what time is it", CommandParser.Intent.TIME, null, null),
            new PhraseCase("Please what time is it?", CommandParser.Intent.TIME, null, null),
            new PhraseCase("Could you tell me the time!", CommandParser.Intent.TIME, null, null),
            new PhraseCase("what is the time", CommandParser.Intent.TIME, null, null),
            new PhraseCase("current time please", CommandParser.Intent.TIME, null, null),
            new PhraseCase("what is the date", CommandParser.Intent.DATE, null, null),
            new PhraseCase("What date is it?", CommandParser.Intent.DATE, null, null),
            new PhraseCase("would you tell me the date", CommandParser.Intent.DATE, null, null),
            new PhraseCase("what is today's date", CommandParser.Intent.DATE, null, null),
            new PhraseCase("add note buy milk", CommandParser.Intent.ADD_NOTE, "buy milk", null),
            new PhraseCase(
                "Please add note Call Alice at 5 PM.",
                CommandParser.Intent.ADD_NOTE,
                "Call Alice at 5 PM",
                null),
            new PhraseCase(
                "could you add note finish Java report",
                CommandParser.Intent.ADD_NOTE,
                "finish Java report",
                null),
            new PhraseCase(
                "remember renew library books",
                CommandParser.Intent.ADD_NOTE,
                "renew library books",
                null),
            new PhraseCase(
                "take note check CI status",
                CommandParser.Intent.ADD_NOTE,
                "check CI status",
                null),
            new PhraseCase("list notes", CommandParser.Intent.LIST_NOTES, null, null),
            new PhraseCase("please list my notes", CommandParser.Intent.LIST_NOTES, null, null),
            new PhraseCase("show my notes", CommandParser.Intent.LIST_NOTES, null, null),
            new PhraseCase("open notes", CommandParser.Intent.OPEN_NOTES, null, null),
            new PhraseCase("could you open my notes", CommandParser.Intent.OPEN_NOTES, null, null),
            new PhraseCase("set timer 5 minutes", CommandParser.Intent.SET_TIMER, null, 5),
            new PhraseCase("set timer five minutes", CommandParser.Intent.SET_TIMER, null, 5),
            new PhraseCase(
                "please set a timer for twenty-five minutes",
                CommandParser.Intent.SET_TIMER,
                null,
                25),
            new PhraseCase(
                "could you set timer thirty two minutes",
                CommandParser.Intent.SET_TIMER,
                null,
                32),
            new PhraseCase("set timer 1 minute", CommandParser.Intent.SET_TIMER, null, 1),
            new PhraseCase("set timer a minute", CommandParser.Intent.SET_TIMER, null, 1),
            new PhraseCase("timer fifteen minutes", CommandParser.Intent.SET_TIMER, null, 15),
            new PhraseCase("help", CommandParser.Intent.HELP, null, null),
            new PhraseCase("what can you do?", CommandParser.Intent.HELP, null, null),
            new PhraseCase("stop listening", CommandParser.Intent.STOP_LISTENING, null, null),
            new PhraseCase("please stop listening.", CommandParser.Intent.STOP_LISTENING, null, null),
            new PhraseCase("exit", CommandParser.Intent.STOP_LISTENING, null, null),
            new PhraseCase("add note   ", CommandParser.Intent.UNKNOWN, null, null),
            new PhraseCase("set timer zero minutes", CommandParser.Intent.UNKNOWN, null, null),
            new PhraseCase("play classical music", CommandParser.Intent.UNKNOWN, null, null),
            new PhraseCase("", CommandParser.Intent.UNKNOWN, null, null));

    assertTrue(cases.size() >= 30);
    for (PhraseCase item : cases) {
      CommandParser.ParsedCommand parsed = parser.parse(item.phrase());
      assertEquals(item.intent(), parsed.intent(), "Mismatch for phrase: " + item.phrase());
      assertEquals(item.expectedArg(), parsed.textArgument(), "Arg mismatch: " + item.phrase());
      assertEquals(item.expectedMinutes(), parsed.minutes(), "Minutes mismatch: " + item.phrase());
    }
    assertNull(CommandParser.parseNumberToken("not a number"));
  }

  @Test
  void notesPersistAcrossSeparateStoreInstances(@TempDir Path tempDir) {
    Path notesFile = tempDir.resolve("sub").resolve("notes.json");
    NoteStore writer = new NoteStore(notesFile, FIXED_CLOCK);
    NoteStore.NoteEntry first = writer.addNote("Review PR #42");
    NoteStore.NoteEntry second = writer.addNote("Buy groceries");

    assertEquals(1L, first.id());
    assertEquals(2L, second.id());
    assertThrows(VoiceException.class, () -> writer.addNote("  "));

    NoteStore reader = new NoteStore(notesFile, FIXED_CLOCK);
    List<NoteStore.NoteEntry> reloaded = reader.listNotes();
    assertEquals(2, reloaded.size());
    assertEquals("Review PR #42", reloaded.get(0).text());
    assertEquals("2026-11-26T09:15:30Z", reloaded.get(0).createdAt());
    assertEquals("Buy groceries", reloaded.get(1).text());
  }

  @Test
  void lowConfidenceIsRejectedAndUnknownPhrasesReturnDidNotUnderstand(@TempDir Path tempDir) {
    NoteStore notes = new NoteStore(tempDir.resolve("notes.json"), FIXED_CLOCK);
    List<String> asyncNotifications = new ArrayList<>();
    try (TimerService timers = new TimerService(FIXED_CLOCK, (min, task) -> task.run());
        FakeRecognizer fake =
            new FakeRecognizer(
                List.of(
                    new Recognizer.RecognitionResult("add note secret", 0.35, false),
                    new Recognizer.RecognitionResult("add note confirmed item", 0.92, false),
                    new Recognizer.RecognitionResult("launch spaceship", 0.95, false),
                    new Recognizer.RecognitionResult("stop listening", 0.90, false)))) {
      CommandRegistry registry =
          new CommandRegistry(new CommandParser(), notes, timers, FIXED_CLOCK, 0.60, null);

      CommandRegistry.ExecutionResult rejected =
          registry.handle(fake.nextCommand(), asyncNotifications::add);
      assertFalse(rejected.executed());
      assertTrue(notes.listNotes().isEmpty());

      CommandRegistry.ExecutionResult accepted =
          registry.handle(fake.nextCommand(), asyncNotifications::add);
      assertTrue(accepted.executed());
      assertEquals(1, notes.listNotes().size());

      CommandRegistry.ExecutionResult unknown =
          registry.handle(fake.nextCommand(), asyncNotifications::add);
      assertFalse(unknown.executed());
      assertTrue(unknown.response().toLowerCase(Locale.ROOT).contains("didn't understand"));

      CommandRegistry.ExecutionResult stopped =
          registry.handle(fake.nextCommand(), asyncNotifications::add);
      assertTrue(stopped.shouldStop());
      assertTrue(fake.nextCommand().endOfStream());
    }
  }

  @Test
  void textModeRunsEndToEndWithDeterministicTimersAndNotes(@TempDir Path tempDir) {
    NoteStore notes = new NoteStore(tempDir.resolve("notes.json"), FIXED_CLOCK);
    String inputScript =
        """
        what time is it
        what is the date
        add note Prepare demo slides
        list notes
        open notes
        set timer five minutes
        open garage door
        help
        stop listening
        should never run
        """;
    StringWriter outBuffer = new StringWriter();
    List<String> timerEvents = new ArrayList<>();
    List<String> spoken = new ArrayList<>();

    try (TimerService timers = new TimerService(FIXED_CLOCK, (min, task) -> task.run());
        TextInputRecognizer textInput =
            new TextInputRecognizer(new StringReader(inputScript), true)) {
      CommandRegistry registry =
          new CommandRegistry(
              new CommandParser(), notes, timers, FIXED_CLOCK, 0.60, spoken::add);
      registry.runLoop(textInput, new PrintWriter(outBuffer), timerEvents::add);
    }

    String output = outBuffer.toString();
    assertTrue(output.contains("09:15:30"));
    assertTrue(output.contains("2026-11-26"));
    assertTrue(output.contains("Added note #1: Prepare demo slides"));
    assertTrue(output.contains("Notes file:"));
    assertTrue(output.contains("Timer #1 set for 5 minute(s)."));
    assertTrue(output.toLowerCase(Locale.ROOT).contains("didn't understand"));
    assertTrue(output.contains("Supported commands:"));
    assertTrue(output.contains("Stopping listener"));
    assertFalse(output.contains("should never run"));
    assertEquals(1, timerEvents.size());
    assertTrue(timerEvents.get(0).contains("5 min"));
    assertEquals(9, spoken.size());
  }

  @Test
  void voskJsonParserAndMissingModelHandlingAreDeterministic(@TempDir Path tempDir) {
    String sampleJson =
        """
        {
          "result" : [
            { "conf" : 0.90, "end" : 0.5, "start" : 0.1, "word" : "set" },
            { "conf" : 0.70, "end" : 0.9, "start" : 0.5, "word" : "timer" }
          ],
          "text" : "set timer"
        }
        """;
    Recognizer.RecognitionResult parsed = VoskRecognizer.parseVoskJson(sampleJson);
    assertEquals("set timer", parsed.text());
    assertEquals(0.80, parsed.confidence(), 1e-6);

    assertThrows(VoiceException.class, () -> new VoskRecognizer(tempDir.resolve("missing-model")));
    assertFalse(VoskRecognizer.isHardwareAndModelReady(tempDir.resolve("missing-model")));
  }
}
