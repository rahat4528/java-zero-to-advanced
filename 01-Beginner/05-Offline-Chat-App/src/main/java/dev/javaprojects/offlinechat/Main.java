package dev.javaprojects.offlinechat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Random;
import java.util.Scanner;

/** Console REPL entry point for the offline rule-based chat application. */
public final class Main {
  private static final System.Logger LOGGER = System.getLogger(Main.class.getName());

  private Main() {}

  /** Launches the offline chat session using {@code rules.txt} and {@code chat_history.txt}. */
  public static void main(String[] args) {
    Clock clock = Clock.systemDefaultZone();
    Path rulesPath = Path.of(args.length > 0 ? args[0] : "rules.txt");
    Path historyPath = Path.of(args.length > 1 ? args[1] : "chat_history.txt");

    try {
      RuleEngine.LoadResult loaded = RuleEngine.loadOrDefault(rulesPath, new Random(), clock);
      for (String warning : loaded.warnings()) {
        System.out.println("Rule warning: " + warning);
      }
      HistoryStore store = new HistoryStore(historyPath);
      ChatSession session = new ChatSession(loaded.engine(), store, clock);

      System.out.println("=== Offline Chat App ===");
      System.out.println(
          "Loaded "
              + loaded.engine().ruleCount()
              + " rule(s) and "
              + session.history().size()
              + " history message(s). Type /help for commands.");

      try (Scanner scanner = new Scanner(System.in, StandardCharsets.UTF_8)) {
        while (true) {
          System.out.print(session.userName() + "> ");
          if (!scanner.hasNextLine()) {
            session.handleLine("/exit");
            break;
          }
          ChatSession.TurnResult turn = session.handleLine(scanner.nextLine());
          for (String out : turn.outputLines()) {
            System.out.println(out);
          }
          if (turn.shouldExit()) {
            break;
          }
        }
      }
    } catch (IOException ex) {
      LOGGER.log(System.Logger.Level.ERROR, "Failed to initialize offline chat", ex);
      System.err.println("Error: " + ex.getMessage());
      System.exit(1);
    }
  }
}
