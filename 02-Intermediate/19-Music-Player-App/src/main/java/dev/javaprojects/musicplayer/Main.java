package dev.javaprojects.musicplayer;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import javax.swing.SwingUtilities;

/** Swing and headless demo entry point for Music Player App. */
public final class Main {
  private Main() {}

  /** Parses CLI flags and launches the GUI window or {@code --demo} verification. */
  public static void main(String[] args) {
    try {
      run(args);
    } catch (MusicException ex) {
      System.err.println("Error: " + ex.getMessage());
      System.exit(2);
    }
  }

  static void run(String[] args) {
    Path sessionPath = Path.of(System.getProperty("user.home"), ".music-player-app", "session.json");
    boolean demo = false;
    for (int index = 0; index < args.length; index++) {
      String arg = args[index];
      switch (arg) {
        case "--help", "-h" -> {
          printUsage();
          return;
        }
        case "--demo" -> demo = true;
        case "--session" -> {
          if (index + 1 >= args.length) {
            throw new MusicException("Missing path after --session");
          }
          sessionPath = Path.of(args[++index]);
        }
        default -> throw new MusicException("Unknown option: " + arg);
      }
    }

    if (demo) {
      runDemo();
      return;
    }

    final Path resolvedSession = sessionPath;
    SwingUtilities.invokeLater(
        () -> {
          PlayerController controller =
              new PlayerController(
                  new PlaylistModel(),
                  new PlaybackQueue(new Random()),
                  new AudioEngine.SoundAudioEngine(),
                  new SessionStore(resolvedSession));
          controller.restoreSession();
          MusicFrame frame = new MusicFrame(controller);
          frame.setVisible(true);
        });
  }

  private static void runDemo() {
    Path tempDir = null;
    try {
      tempDir = Files.createTempDirectory("music-player-demo-");
      Path wav1 = WavFactory.writeSineWav(tempDir.resolve("Cafe — Élan.wav"), 440, 1000);
      Path wav2 = WavFactory.writeSineWav(tempDir.resolve("second.wav"), 587, 1000);
      Path missing = tempDir.resolve("missing.mp3");
      Path playlistFile = tempDir.resolve("mix.m3u8");
      Path sessionFile = tempDir.resolve("session.json");

      try (PlayerController controller =
          new PlayerController(
              new PlaylistModel(),
              new PlaybackQueue(new Random(42L)),
              new AudioEngine.NullAudioEngine(),
              new SessionStore(sessionFile))) {
        controller.addFiles(List.of(wav1, missing, wav2));
        controller.savePlaylist(playlistFile);
        controller.loadPlaylist(playlistFile);
        controller.setShuffle(true);
        controller.playTrack(0);
        controller.next();
        System.out.printf(
            Locale.ROOT,
            "DemoTracks=%d Track1DurationMs=%d ActiveTrack=%s MissingStatus=%s Shuffle=%s%n",
            controller.tracks().size(),
            controller.tracks().get(0).durationMs(),
            controller.currentTrack().title(),
            controller.tracks().get(1).status(),
            controller.isShuffle());
      }
    } catch (Exception ex) {
      throw new MusicException("Music demo failed: " + ex.getMessage(), ex);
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
    } catch (Exception ignored) {
      // Best-effort cleanup of temp demo directory.
    }
  }

  private static void printUsage() {
    System.out.println(
        """
        Usage: java -jar music-player-app.jar [options]
          --session <file>  Custom JSON session persistence file
          --demo            Generate synthetic WAVs, verify M3U8, queue, and corrupt-skip flow
          -h, --help        Show help
        """);
  }
}
