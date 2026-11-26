package dev.javaprojects.notessaver;

import java.awt.GraphicsEnvironment;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Locale;
import javax.swing.SwingUtilities;

/** Entry point launching the Swing Notes Saver app or running {@code --snapshot}. */
public final class Main {
  private Main() {}

  /** Supports {@code --db <path>} and {@code --snapshot} CLI verification. */
  public static void main(String[] args) {
    boolean snapshot = false;
    Path dbPath = Path.of("notes.db");

    for (int i = 0; i < args.length; i++) {
      switch (args[i]) {
        case "--snapshot" -> snapshot = true;
        case "--db" -> {
          if (i + 1 >= args.length) {
            System.err.println("Missing file path after --db");
            System.exit(1);
            return;
          }
          dbPath = Path.of(args[++i]);
        }
        case "--help", "-h" -> {
          System.out.println("Usage: notes-saver [--db notes.db] [--snapshot]");
          return;
        }
        default -> {
          System.err.println("Unknown option: " + args[i]);
          System.exit(1);
          return;
        }
      }
    }

    if (snapshot) {
      runSnapshot();
      return;
    }

    if (GraphicsEnvironment.isHeadless()) {
      System.err.println("Headless environment detected. Pass --snapshot for CLI verification.");
      System.exit(1);
      return;
    }

    final NoteRepository repo;
    try {
      repo = NoteRepository.openFile(dbPath, Clock.systemUTC());
    } catch (NotesException ex) {
      System.err.println("Database error: " + ex.getMessage());
      System.exit(1);
      return;
    }

    final Scheduler scheduler = new ExecutorScheduler();
    SwingUtilities.invokeLater(
        () -> {
          NotesFrame frame = new NotesFrame(repo, scheduler);
          frame.addWindowListener(
              new WindowAdapter() {
                @Override
                public void windowClosed(WindowEvent e) {
                  scheduler.close();
                  repo.close();
                }
              });
          frame.setVisible(true);
        });
  }

  private static void runSnapshot() {
    try (NoteRepository repo = NoteRepository.openInMemory(Clock.systemUTC())) {
      Note n =
          repo.create(
              "Sprint Plan",
              "Review **API specs** & ignore <script>alert('xss')</script>.",
              "Java, SQLite, java , architecture",
              true);
      String html = new MarkdownRenderer().renderToSafeHtml(n.title(), n.body());
      System.out.printf(
          Locale.ROOT,
          "Notes Snapshot -> FTS5=%s | Active=%d | Tags=%s | SafeHtmlEscaped=%s%n",
          repo.isFts5Enabled(),
          repo.listNotes(false).size(),
          TagParser.join(n.tags()),
          !html.contains("<script>"));
    }
  }
}
