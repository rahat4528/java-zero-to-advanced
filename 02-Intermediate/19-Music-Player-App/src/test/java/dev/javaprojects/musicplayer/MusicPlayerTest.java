package dev.javaprojects.musicplayer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.GraphicsEnvironment;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.OptionalInt;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MusicPlayerTest {
  @Test
  void queueCoversAllRepeatAndShuffleModeCombinations() {
    PlaybackQueue empty = new PlaybackQueue(new Random(1L));
    assertEquals(OptionalInt.empty(), empty.next(true));
    assertEquals(OptionalInt.empty(), empty.previous());

    // Repeat OFF sequential
    PlaybackQueue seqOff = new PlaybackQueue(new Random(1L));
    seqOff.setTrackCount(3, 0);
    seqOff.setRepeatMode(PlaybackQueue.RepeatMode.OFF);
    assertEquals(OptionalInt.of(1), seqOff.next(true));
    assertEquals(OptionalInt.of(2), seqOff.next(true));
    assertEquals(OptionalInt.empty(), seqOff.next(true));
    assertEquals(OptionalInt.of(1), seqOff.previous());

    // Repeat ALL sequential wraps around
    PlaybackQueue seqAll = new PlaybackQueue(new Random(1L));
    seqAll.setTrackCount(3, 2);
    seqAll.setRepeatMode(PlaybackQueue.RepeatMode.ALL);
    assertEquals(OptionalInt.of(0), seqAll.next(true));

    // Repeat ONE stays on active track
    PlaybackQueue repeatOne = new PlaybackQueue(new Random(1L));
    repeatOne.setTrackCount(3, 1);
    repeatOne.setRepeatMode(PlaybackQueue.RepeatMode.ONE);
    assertEquals(OptionalInt.of(1), repeatOne.next(true));
    assertEquals(OptionalInt.of(1), repeatOne.next(false));

    // Shuffle OFF vs Shuffle ALL cycles every item once before any repeat
    PlaybackQueue shufOff = new PlaybackQueue(new Random(42L));
    shufOff.setTrackCount(5, 0);
    shufOff.setRepeatMode(PlaybackQueue.RepeatMode.OFF);
    shufOff.setShuffle(true);
    Set<Integer> seen = new HashSet<>();
    seen.add(shufOff.currentIndex());
    for (int step = 0; step < 4; step++) {
      OptionalInt nxt = shufOff.next(true);
      assertTrue(nxt.isPresent());
      assertTrue(seen.add(nxt.getAsInt()), "Repeated before full cycle!");
    }
    assertEquals(5, seen.size());
    assertEquals(OptionalInt.empty(), shufOff.next(true));

    // Shuffle + Repeat ALL starts fresh cycle cleanly
    shufOff.setRepeatMode(PlaybackQueue.RepeatMode.ALL);
    assertTrue(shufOff.next(true).isPresent());

    // Drag reorder keeps active index aligned
    PlaybackQueue moveQueue = new PlaybackQueue(new Random(1L));
    moveQueue.setTrackCount(4, 1);
    moveQueue.onTrackMoved(1, 3);
    assertEquals(3, moveQueue.currentIndex());
    moveQueue.onTrackMoved(0, 2);
    assertEquals(3, moveQueue.currentIndex());
    moveQueue.onTrackMoved(0, 3);
    assertEquals(2, moveQueue.currentIndex());
  }

  @Test
  void m3u8RoundTripPreservesRelativePathsAndUtf8Titles(@TempDir Path tempDir) throws Exception {
    Path musicDir = tempDir.resolve("albums").resolve("jazz");
    Path t1 = WavFactory.writeSineWav(musicDir.resolve("Café — Élan.wav"), 440, 1000);
    Path t2 = WavFactory.writeSineWav(musicDir.resolve("Night Song №2.wav"), 523, 1000);

    Path m3uFile = tempDir.resolve("albums").resolve("favorites.m3u8");
    List<Track> originals =
        List.of(
            new Track(t1, "Café — Élan", 1000L, Track.Status.READY, ""),
            new Track(t2, "Night Song №2", 1000L, Track.Status.READY, ""));

    M3uCodec.saveM3u8(m3uFile, originals);
    String raw = Files.readString(m3uFile, StandardCharsets.UTF_8);
    assertTrue(raw.startsWith("#EXTM3U"));
    assertTrue(raw.contains("jazz/Café — Élan.wav"));
    assertFalse(raw.contains(tempDir.toString()));

    List<Track> loaded = M3uCodec.loadM3u8(m3uFile);
    assertEquals(2, loaded.size());
    assertEquals(t1.toAbsolutePath().normalize(), loaded.get(0).path());
    assertEquals("Café — Élan", loaded.get(0).title());
    assertEquals(1000L, loaded.get(0).durationMs());
  }

  @Test
  void removingCurrentTrackUpdatesPlaybackAndHandlesEmptyPlaylist(@TempDir Path tempDir) {
    Path wav1 = WavFactory.writeSineWav(tempDir.resolve("01.wav"), 440, 1000);
    Path wav2 = WavFactory.writeSineWav(tempDir.resolve("02.wav"), 550, 1000);
    Path wav3 = WavFactory.writeSineWav(tempDir.resolve("03.wav"), 660, 1000);

    AudioEngine.NullAudioEngine engine = new AudioEngine.NullAudioEngine();
    try (PlayerController controller =
        new PlayerController(
            new PlaylistModel(),
            new PlaybackQueue(new Random(3L)),
            engine,
            new SessionStore(tempDir.resolve("session.json")))) {
      controller.addFiles(List.of(wav1, wav2, wav3));
      controller.playTrack(1);
      assertEquals("02", controller.currentTrack().title());
      assertTrue(engine.isPlaying());

      // Removing currently playing middle track advances smoothly to new index 1 ("03")
      controller.removeTrack(1);
      assertEquals(2, controller.tracks().size());
      assertEquals("03", controller.currentTrack().title());
      assertEquals(PlayerController.State.PLAYING, controller.state());

      // Remove remaining tracks down to empty playlist -> cleanly STOPPED
      controller.removeTrack(1);
      controller.removeTrack(0);
      assertTrue(controller.tracks().isEmpty());
      assertNull(controller.currentTrack());
      assertEquals(PlayerController.State.STOPPED, controller.state());

      // Empty playlist controls remain safe no-ops
      controller.togglePlayPause();
      controller.next();
      controller.previous();
      assertEquals(PlayerController.State.STOPPED, controller.state());
    }
  }

  @Test
  void generatedOneSecondWavDurationSkipsCorruptAndRestoresSession(@TempDir Path tempDir)
      throws Exception {
    Path validWav = WavFactory.writeSineWav(tempDir.resolve("tone.wav"), 440, 1000);
    Path corruptFile = tempDir.resolve("corrupt.wav");
    Files.writeString(corruptFile, "not a riff wav header", StandardCharsets.UTF_8);
    Path missingFile = tempDir.resolve("gone.mp3");
    Path sessionFile = tempDir.resolve("session.json");

    AudioEngine.NullAudioEngine engine = new AudioEngine.NullAudioEngine();
    AudioEngine.AudioInfo info = engine.inspectFile(validWav);
    assertTrue(info.durationMs() >= 990L && info.durationMs() <= 1010L);
    assertThrows(MusicException.class, () -> engine.inspectFile(corruptFile));

    try (PlayerController first =
        new PlayerController(
            new PlaylistModel(),
            new PlaybackQueue(new Random(7L)),
            engine,
            new SessionStore(sessionFile))) {
      first.addFiles(List.of(corruptFile, missingFile, validWav));
      assertEquals(Track.Status.MISSING_OR_CORRUPT, first.tracks().get(0).status());
      assertEquals(Track.Status.MISSING_OR_CORRUPT, first.tracks().get(1).status());
      assertEquals(Track.Status.READY, first.tracks().get(2).status());

      // Starting at corrupt index 0 automatically skips to valid index 2
      first.playTrack(0);
      assertEquals(2, first.currentIndex());
      assertEquals("tone", first.currentTrack().title());

      first.seekRelativeSeconds(5);
      assertEquals(1000L, first.currentPositionMs());
      first.setVolume(0.55);
      first.toggleMute();
      first.setShuffle(true);
    }

    // Separate controller restores saved session settings & tracks
    try (PlayerController restored =
        new PlayerController(
            new PlaylistModel(),
            new PlaybackQueue(new Random(7L)),
            new AudioEngine.NullAudioEngine(),
            new SessionStore(sessionFile))) {
      restored.restoreSession();
      assertEquals(3, restored.tracks().size());
      assertEquals(2, restored.currentIndex());
      assertEquals(0.55, restored.volume(), 1e-6);
      assertTrue(restored.isMuted());
      assertTrue(restored.isShuffle());
    }
  }

  @Test
  void swingMusicFrameMountsAndDisposesCleanlyOnEdt(@TempDir Path tempDir) throws Exception {
    Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Requires display");
    Path wav = WavFactory.writeSineWav(tempDir.resolve("ui.wav"), 440, 1000);
    try (PlayerController controller =
        new PlayerController(
            new PlaylistModel(),
            new PlaybackQueue(new Random(1L)),
            new AudioEngine.NullAudioEngine(),
            new SessionStore(tempDir.resolve("ui-session.json")))) {
      controller.addFiles(List.of(wav));
      AtomicReference<MusicFrame> frameRef = new AtomicReference<>();
      SwingUtilities.invokeAndWait(
          () -> {
            MusicFrame frame = new MusicFrame(controller);
            frameRef.set(frame);
            assertEquals(1, frame.trackRowCount());
            frame.dispose();
          });
      assertFalse(frameRef.get().isDisplayable());
    }
  }
}
