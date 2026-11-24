package dev.javaprojects.offlinechat;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Coordinates chat state, truncation, history commands, and bot replies. */
public final class ChatSession {
  /** Maximum characters accepted per user message before truncation. */
  public static final int MAX_INPUT_CHARS = 1000;
  private static final String BOT_NAME = "Bot";

  private final RuleEngine ruleEngine;
  private final HistoryStore historyStore;
  private final Clock clock;
  private final List<Message> history = new ArrayList<>();
  private String userName = "You";

  /** Creates a chat session and reloads persisted history if available. */
  public ChatSession(RuleEngine ruleEngine, HistoryStore historyStore, Clock clock)
      throws IOException {
    this.ruleEngine = Objects.requireNonNull(ruleEngine, "ruleEngine must not be null");
    this.historyStore = Objects.requireNonNull(historyStore, "historyStore must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.history.addAll(historyStore.load());
  }

  /** Returns the active user label. */
  public String userName() {
    return userName;
  }

  /** Returns an immutable snapshot of the conversation history. */
  public List<Message> history() {
    return List.copyOf(history);
  }

  /** Processes one line of user input and returns output lines plus exit signal. */
  public TurnResult handleLine(String rawInput) {
    CommandParser.ParsedInput parsed = CommandParser.parse(rawInput);
    if (parsed instanceof CommandParser.ParsedInput.Empty) {
      return new TurnResult(List.of(), false);
    }
    if (parsed instanceof CommandParser.ParsedInput.Help) {
      return new TurnResult(
          List.of(
              "Commands: /help, /history [n], /clear, /save, /name <new>, /exit"),
          false);
    }
    if (parsed instanceof CommandParser.ParsedInput.History histCmd) {
      if (history.isEmpty()) {
        return new TurnResult(List.of("History is empty."), false);
      }
      int total = history.size();
      int count = histCmd.limit().orElse(total);
      int start = Math.max(0, total - count);
      List<String> lines = new ArrayList<>();
      for (int i = start; i < total; i++) {
        lines.add(history.get(i).formatDisplay(clock.getZone()));
      }
      return new TurnResult(List.copyOf(lines), false);
    }
    if (parsed instanceof CommandParser.ParsedInput.Clear) {
      history.clear();
      return new TurnResult(List.of("Chat history cleared (use /save to persist)."), false);
    }
    if (parsed instanceof CommandParser.ParsedInput.Save) {
      try {
        historyStore.save(history);
        return new TurnResult(
            List.of("Saved " + history.size() + " message(s) to history."), false);
      } catch (IOException ex) {
        return new TurnResult(List.of("Failed to save history: " + ex.getMessage()), false);
      }
    }
    if (parsed instanceof CommandParser.ParsedInput.Rename renameCmd) {
      String sanitized = renameCmd.newName().replace("|", "").trim();
      if (sanitized.isEmpty()) {
        return new TurnResult(List.of("Name cannot be empty."), false);
      }
      this.userName = sanitized;
      return new TurnResult(List.of("Display name updated to '" + userName + "'."), false);
    }
    if (parsed instanceof CommandParser.ParsedInput.Exit) {
      try {
        historyStore.save(history);
      } catch (IOException ex) {
        return new TurnResult(
            List.of("Warning: failed to save history on exit: " + ex.getMessage(), "Goodbye."),
            true);
      }
      return new TurnResult(List.of("History saved. Goodbye!"), true);
    }
    if (parsed instanceof CommandParser.ParsedInput.InvalidCommand invalid) {
      return new TurnResult(List.of(invalid.message()), false);
    }

    String text = ((CommandParser.ParsedInput.ChatText) parsed).text();
    List<String> output = new ArrayList<>();
    if (text.length() > MAX_INPUT_CHARS) {
      text = text.substring(0, MAX_INPUT_CHARS);
      output.add(
          "Notice: input exceeded "
              + MAX_INPUT_CHARS
              + " characters and was truncated.");
    }

    Instant now = clock.instant();
    Message userMsg = new Message(now, userName, text);
    history.add(userMsg);
    String botText = ruleEngine.replyTo(text);
    Message botMsg = new Message(clock.instant(), BOT_NAME, botText);
    history.add(botMsg);
    output.add(botMsg.formatDisplay(clock.getZone()));
    return new TurnResult(List.copyOf(output), false);
  }

  /** Outcome of processing one REPL line. */
  public record TurnResult(List<String> outputLines, boolean shouldExit) {}
}
