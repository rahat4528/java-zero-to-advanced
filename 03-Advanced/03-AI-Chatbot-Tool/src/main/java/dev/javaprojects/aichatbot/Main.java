package dev.javaprojects.aichatbot;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Locale;

/** CLI entry point for AI Chatbot Tool with MOCK fallback and Ctrl+C cancellation hook. */
public final class Main {
  private Main() {}

  /** Parses options, selects HTTP vs MOCK backend, registers Ctrl+C hook, and launches REPL. */
  public static void main(String[] args) {
    try {
      run(args);
    } catch (ChatbotException | IOException ex) {
      System.err.println("Error: " + ex.getMessage());
      System.exit(2);
    }
  }

  static void run(String[] args) throws IOException {
    boolean forceMock = false;
    boolean demo = false;
    for (String arg : args) {
      switch (arg) {
        case "--help", "-h" -> {
          printUsage();
          return;
        }
        case "--mock" -> forceMock = true;
        case "--demo" -> demo = true;
        default -> throw new ChatbotException("Unknown option: " + arg);
      }
    }

    if (demo) {
      runDemo();
      return;
    }

    Config cfg = Config.fromSystemEnv();
    ChatBackend backend =
        (forceMock || cfg.isMockMode())
            ? new ChatBackend.MockChatBackend()
            : new ChatBackend.HttpChatBackend(
                cfg,
                new HttpTransport.JdkHttpTransport(Duration.ofSeconds(10)),
                msg -> System.getLogger(Main.class.getName()).log(System.Logger.Level.INFO, msg));

    Thread shutdownHook = new Thread(backend::cancelActive, "chatbot-ctrl-c-cancel");
    Runtime.getRuntime().addShutdownHook(shutdownHook);
    try {
      PrintWriter out =
          new PrintWriter(new OutputStreamWriter(System.out, StandardCharsets.UTF_8), true);
      Conversation convo = new Conversation(cfg.model(), "You are a concise engineering assistant.");
      CommandProcessor processor = new CommandProcessor(cfg, convo, backend, out);
      BufferedReader in =
          new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
      processor.runRepl(in);
    } finally {
      try {
        Runtime.getRuntime().removeShutdownHook(shutdownHook);
      } catch (IllegalStateException ignored) {
        // VM shutdown already in progress.
      }
    }
  }

  private static void runDemo() {
    Path tempDir = null;
    try {
      tempDir = Files.createTempDirectory("chatbot-demo-");
      Path jsonSave = tempDir.resolve("transcript.json");
      Config cfg = Config.fromEnvMap(java.util.Map.of());
      ChatBackend backend = new ChatBackend.MockChatBackend();
      Conversation convo = new Conversation(cfg.model(), "Be concise.");
      PrintWriter out =
          new PrintWriter(new OutputStreamWriter(System.out, StandardCharsets.UTF_8), true);
      CommandProcessor processor = new CommandProcessor(cfg, convo, backend, out);

      String script =
          String.format(
              Locale.ROOT,
              """
              Hello Java 21
              /tokens
              /save %s
              /new
              /load %s
              /exit
              """,
              jsonSave,
              jsonSave);
      processor.runRepl(new BufferedReader(new StringReader(script)));
      System.out.printf(
          Locale.ROOT,
          "Demo Mode=%s TurnsAfterReload=%d TranscriptBytes=%d%n",
          backend.modeName(),
          convo.history().size(),
          Files.size(jsonSave));
    } catch (Exception ex) {
      throw new ChatbotException("Chatbot demo failed: " + ex.getMessage(), ex);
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
      // Best-effort temp cleanup.
    }
  }

  private static void printUsage() {
    System.out.println(
        """
        Usage: java -jar ai-chatbot-tool.jar [options]
          --mock      Force offline MOCK backend even if LLM_API_KEY is set
          --demo      Run deterministic mock REPL, token budgeting, and JSON save/load demo
          -h, --help  Show help

        Environment variables:
          LLM_API_KEY          API bearer token (if unset, MOCK mode runs with a visible notice)
          LLM_BASE_URL         Base API URL (default: https://api.openai.com/v1)
          LLM_MODEL            Default model (default: gpt-4o-mini)
          LLM_MAX_TOKENS       Context window cap (default: 4096)
          LLM_TIMEOUT_SECONDS  Per-request HTTP timeout (default: 30)
        """);
  }
}
