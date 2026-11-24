package dev.javaprojects.offlinechat;

import java.util.Locale;
import java.util.Objects;
import java.util.OptionalInt;

/** Parses user chat lines into slash commands or plain chat messages. */
public final class CommandParser {
  private CommandParser() {}

  /** Parsed user input representation. */
  public sealed interface ParsedInput
      permits ParsedInput.Help,
          ParsedInput.History,
          ParsedInput.Clear,
          ParsedInput.Save,
          ParsedInput.Rename,
          ParsedInput.Exit,
          ParsedInput.InvalidCommand,
          ParsedInput.ChatText,
          ParsedInput.Empty {
    /** Shows command help. */
    record Help() implements ParsedInput {}

    /** Displays full history or the last {@code limit} messages. */
    record History(OptionalInt limit) implements ParsedInput {}

    /** Clears active history. */
    record Clear() implements ParsedInput {}

    /** Saves history to disk immediately. */
    record Save() implements ParsedInput {}

    /** Updates the user's sender label. */
    record Rename(String newName) implements ParsedInput {}

    /** Exits the chat session. */
    record Exit() implements ParsedInput {}

    /** Unknown command or invalid arguments. */
    record InvalidCommand(String message) implements ParsedInput {}

    /** Regular message for the bot. */
    record ChatText(String text) implements ParsedInput {}

    /** Empty or whitespace-only input. */
    record Empty() implements ParsedInput {}
  }

  /** Parses raw line input while normalizing extra spaces around slash commands. */
  public static ParsedInput parse(String rawInput) {
    if (rawInput == null) {
      return new ParsedInput.Empty();
    }
    String trimmed = rawInput.trim();
    if (trimmed.isEmpty()) {
      return new ParsedInput.Empty();
    }
    if (!trimmed.startsWith("/")) {
      return new ParsedInput.ChatText(trimmed);
    }

    String[] parts = trimmed.split("\\s+", 2);
    String cmd = parts[0].toLowerCase(Locale.ROOT);
    String arg = parts.length > 1 ? parts[1].trim() : "";

    return switch (cmd) {
      case "/help" ->
          arg.isEmpty()
              ? new ParsedInput.Help()
              : new ParsedInput.InvalidCommand("Usage: /help (takes no arguments)");
      case "/clear" ->
          arg.isEmpty()
              ? new ParsedInput.Clear()
              : new ParsedInput.InvalidCommand("Usage: /clear (takes no arguments)");
      case "/save" ->
          arg.isEmpty()
              ? new ParsedInput.Save()
              : new ParsedInput.InvalidCommand("Usage: /save (takes no arguments)");
      case "/exit" ->
          arg.isEmpty()
              ? new ParsedInput.Exit()
              : new ParsedInput.InvalidCommand("Usage: /exit (takes no arguments)");
      case "/name" ->
          arg.isEmpty()
              ? new ParsedInput.InvalidCommand("Missing argument. Usage: /name <new>")
              : new ParsedInput.Rename(arg);
      case "/history" -> parseHistory(arg);
      default -> new ParsedInput.InvalidCommand("Unknown command '" + cmd + "'. Try /help.");
    };
  }

  private static ParsedInput parseHistory(String arg) {
    if (arg.isEmpty()) {
      return new ParsedInput.History(OptionalInt.empty());
    }
    if (arg.contains(" ")) {
      return new ParsedInput.InvalidCommand("Usage: /history [n]");
    }
    try {
      int count = Integer.parseInt(arg);
      if (count <= 0) {
        return new ParsedInput.InvalidCommand("History count must be positive: " + arg);
      }
      return new ParsedInput.History(OptionalInt.of(count));
    } catch (NumberFormatException ex) {
      return new ParsedInput.InvalidCommand("Invalid history count: '" + arg + "'");
    }
  }
}
