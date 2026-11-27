package dev.javaprojects.aichatbot;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Interactive command & chat turn processor implementing {@code /new}, {@code /save},
 * {@code /load}, {@code /system}, {@code /model}, {@code /tokens}, {@code /retry}, and
 * {@code /exit}.
 */
public final class CommandProcessor {
  /** Single line evaluation outcome telling the REPL whether to exit cleanly. */
  public record TurnOutcome(boolean shouldExit, String message) {}

  private final Config config;
  private final Conversation conversation;
  private final ChatBackend backend;
  private final PrintWriter out;

  /** Constructs a command processor wired to active config, session, backend, and output. */
  public CommandProcessor(
      Config config, Conversation conversation, ChatBackend backend, PrintWriter out) {
    this.config = Objects.requireNonNull(config, "config");
    this.conversation = Objects.requireNonNull(conversation, "conversation");
    this.backend = Objects.requireNonNull(backend, "backend");
    this.out = Objects.requireNonNull(out, "out");
  }

  /** Evaluates one trimmed line from the REPL (either slash command or user chat turn). */
  public TurnOutcome processLine(String rawLine) {
    if (rawLine == null || rawLine.isBlank()) {
      return new TurnOutcome(false, "");
    }
    String trimmed = rawLine.trim();
    if (trimmed.startsWith("/")) {
      return handleSlashCommand(trimmed);
    }
    conversation.addUserMessage(trimmed);
    String reply = executePromptWindow();
    return new TurnOutcome(false, reply);
  }

  /** Runs the interactive REPL until {@code /exit} or EOF. */
  public void runRepl(BufferedReader reader) throws IOException {
    if (config.isMockMode() || "MOCK".equals(backend.modeName())) {
      out.println(
          "[Notice] LLM_API_KEY is unset; running in offline MOCK mode (model="
              + conversation.model()
              + "). Set LLM_API_KEY to enable live HTTP streaming.");
    } else {
      out.println(
          "Connected to " + config.baseUrl() + " (model=" + conversation.model() + ").");
    }
    out.println("Type a message or slash command (/new, /save, /load, /system, /model, /tokens, "
        + "/retry, /exit).");
    out.flush();

    String line;
    while ((line = reader.readLine()) != null) {
      try {
        TurnOutcome outcome = processLine(line);
        if (!outcome.message().isBlank() && !line.trim().startsWith("/")) {
          // Assistant streamed response tokens directly; terminate line cleanly.
          out.println();
        } else if (!outcome.message().isBlank()) {
          out.println(outcome.message());
        }
        out.flush();
        if (outcome.shouldExit()) {
          break;
        }
      } catch (ChatbotException ex) {
        out.println("Error: " + SecretRedactor.redact(ex.getMessage(), config.apiKey()));
        out.flush();
      }
    }
  }

  private TurnOutcome handleSlashCommand(String commandLine) {
    String[] parts = commandLine.split("\\s+", 2);
    String cmd = parts[0].toLowerCase(Locale.ROOT);
    String arg = parts.length > 1 ? parts[1].trim() : "";

    return switch (cmd) {
      case "/new" -> {
        conversation.reset();
        yield new TurnOutcome(false, "Started a new conversation.");
      }
      case "/save" -> {
        if (arg.isEmpty()) {
          throw new ChatbotException("Usage: /save <transcript.json>");
        }
        Path file = Path.of(arg);
        conversation.saveJson(file);
        yield new TurnOutcome(false, "Saved transcript to " + file);
      }
      case "/load" -> {
        if (arg.isEmpty()) {
          throw new ChatbotException("Usage: /load <transcript.json>");
        }
        Path file = Path.of(arg);
        conversation.loadJson(file);
        yield new TurnOutcome(
            false, "Loaded " + conversation.history().size() + " turn(s) from " + file);
      }
      case "/system" -> {
        conversation.setSystemPrompt(arg);
        yield new TurnOutcome(false, "System prompt updated.");
      }
      case "/model" -> {
        if (arg.isEmpty()) {
          throw new ChatbotException("Usage: /model <model-name>");
        }
        conversation.setModel(arg);
        yield new TurnOutcome(false, "Model switched to " + conversation.model());
      }
      case "/tokens" -> {
        int windowTokens = conversation.currentWindowTokens(config.maxContextTokens());
        yield new TurnOutcome(
            false,
            String.format(
                Locale.ROOT,
                "Context window estimate: %d / %d tokens across %d turn(s).",
                windowTokens,
                config.maxContextTokens(),
                conversation.buildPromptWindow(config.maxContextTokens()).size()));
      }
      case "/retry" -> {
        conversation.prepareRetryLastUserPrompt();
        String reply = executePromptWindow();
        out.println();
        out.flush();
        yield new TurnOutcome(false, reply);
      }
      case "/exit", "/quit" -> new TurnOutcome(true, "Goodbye.");
      case "/help" ->
          new TurnOutcome(
              false,
              "Commands: /new, /save <file>, /load <file>, /system <text>, /model <id>, "
                  + "/tokens, /retry, /exit");
      default -> throw new ChatbotException("Unknown command: " + cmd);
    };
  }

  private String executePromptWindow() {
    List<Conversation.ChatMessage> window =
        conversation.buildPromptWindow(config.maxContextTokens());
    StringBuilder streamed = new StringBuilder();
    String fullReply =
        backend.streamChat(
            window,
            conversation.model(),
            token -> {
              out.print(token);
              out.flush();
              streamed.append(token);
            });
    String finalAnswer = fullReply == null || fullReply.isEmpty() ? streamed.toString() : fullReply;
    conversation.addAssistantMessage(finalAnswer);
    return finalAnswer;
  }
}
