package dev.javaprojects.offlinechat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.OptionalInt;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class OfflineChatTest {
  private static final Clock FIXED_CLOCK =
      Clock.fixed(Instant.parse("2026-06-15T14:30:00Z"), ZoneOffset.UTC);

  @Test
  void parsesCommandsWithExtraSpacesMissingArgsAndUnknownCommands() {
    assertInstanceOf(CommandParser.ParsedInput.Help.class, CommandParser.parse("  /HELP "));
    CommandParser.ParsedInput.Rename rename =
        assertInstanceOf(
            CommandParser.ParsedInput.Rename.class, CommandParser.parse("  /name   Alex Mercer "));
    assertEquals("Alex Mercer", rename.newName());

    CommandParser.ParsedInput.History hist =
        assertInstanceOf(
            CommandParser.ParsedInput.History.class, CommandParser.parse("/history   5"));
    assertEquals(OptionalInt.of(5), hist.limit());

    CommandParser.ParsedInput.InvalidCommand missingName =
        assertInstanceOf(
            CommandParser.ParsedInput.InvalidCommand.class, CommandParser.parse("/name   "));
    assertTrue(missingName.message().contains("Missing argument"));

    CommandParser.ParsedInput.InvalidCommand unknown =
        assertInstanceOf(
            CommandParser.ParsedInput.InvalidCommand.class, CommandParser.parse("/dance"));
    assertTrue(unknown.message().contains("Unknown command"));

    assertInstanceOf(CommandParser.ParsedInput.Empty.class, CommandParser.parse("   "));
  }

  @Test
  void matchesCaseInsensitiveWildcardsAndDeterministicSeededReplies() {
    String rulesText =
        "# Sample comment\n"
            + "my name is * => Hello {1}! | Hi {1}!\n"
            + "HELLO* => Greeting one | Greeting two | Greeting three\n";

    RuleEngine.LoadResult first = RuleEngine.parse(rulesText, new Random(42L), FIXED_CLOCK);
    RuleEngine.LoadResult second = RuleEngine.parse(rulesText, new Random(42L), FIXED_CLOCK);

    assertTrue(first.warnings().isEmpty());
    String r1 = first.engine().replyTo("MY NAME IS Jordan");
    String r2 = second.engine().replyTo("MY NAME IS Jordan");
    assertEquals(r1, r2);
    assertTrue(r1.contains("Jordan"));

    assertEquals(
        first.engine().replyTo("hello world"),
        second.engine().replyTo("hello world"));
  }

  @Test
  void malformedRulesReportExactLineNumbers() {
    String malformed =
        "# Header\n"
            + "good* => ok\n"
            + "missing arrow line\n"
            + "=> missing pattern\n"
            + "missing reply =>   \n"
            + "blank pipe => | \n";

    RuleEngine.LoadResult result = RuleEngine.parse(malformed, new Random(1L), FIXED_CLOCK);
    assertEquals(1, result.engine().ruleCount());
    assertEquals(4, result.warnings().size());
    assertTrue(result.warnings().get(0).startsWith("Line 3:"));
    assertTrue(result.warnings().get(1).startsWith("Line 4:"));
    assertTrue(result.warnings().get(2).startsWith("Line 5:"));
    assertTrue(result.warnings().get(3).startsWith("Line 6:"));
  }

  @Test
  void historySaveLoadRoundTripAndTenThousandCharTruncation(@TempDir Path tempDir)
      throws IOException {
    Path historyFile = tempDir.resolve("chat_history.txt");
    HistoryStore store = new HistoryStore(historyFile);
    RuleEngine engine =
        RuleEngine.parse("echo * => Got: {1}\n", new Random(7L), FIXED_CLOCK).engine();
    ChatSession session = new ChatSession(engine, store, FIXED_CLOCK);

    // Empty input ignored
    ChatSession.TurnResult emptyTurn = session.handleLine("   ");
    assertTrue(emptyTurn.outputLines().isEmpty());
    assertEquals(0, session.history().size());

    // 10,000 char input truncated to 1,000 with notice
    String huge = "echo " + "x".repeat(9995);
    assertEquals(10_000, huge.length());
    ChatSession.TurnResult hugeTurn = session.handleLine(huge);
    assertTrue(hugeTurn.outputLines().get(0).contains("truncated"));
    assertEquals(1000, session.history().get(0).text().length());

    ChatSession.TurnResult exitTurn = session.handleLine("/exit");
    assertTrue(exitTurn.shouldExit());

    // Reload from disk into fresh session
    ChatSession reloaded = new ChatSession(engine, store, FIXED_CLOCK);
    assertEquals(2, reloaded.history().size());
    assertEquals(1000, reloaded.history().get(0).text().length());
    assertFalse(reloaded.handleLine("/history 1").outputLines().isEmpty());
  }
}
