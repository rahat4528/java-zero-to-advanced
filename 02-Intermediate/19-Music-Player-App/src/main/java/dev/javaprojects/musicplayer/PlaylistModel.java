package dev.javaprojects.musicplayer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Pure domain playlist collection managing supported track additions, folder scanning, reordering,
 * removal, and error status updates without Swing dependencies.
 */
public final class PlaylistModel {
  private static final Set<String> SUPPORTED_EXTS = Set.of(".wav", ".aiff", ".aif", ".au", ".mp3");

  private final List<Track> tracks = new ArrayList<>();

  /** Scans {@code folder} recursively for supported audio files sorted naturally by path. */
  public static List<Path> discoverAudioFiles(Path folder) {
    Objects.requireNonNull(folder, "folder");
    if (!Files.isDirectory(folder)) {
      throw new MusicException("Folder does not exist: " + folder);
    }
    try (var walk = Files.walk(folder)) {
      return walk.filter(Files::isRegularFile)
          .filter(PlaylistModel::isSupportedExtension)
          .sorted(Comparator.comparing(path -> path.toString().toLowerCase(Locale.ROOT)))
          .toList();
    } catch (IOException ex) {
      throw new MusicException("Failed scanning folder: " + folder, ex);
    }
  }

  /** Checks whether filename carries a supported extension (`wav`, `aiff`, `au`, `mp3`). */
  public static boolean isSupportedExtension(Path file) {
    String name = file.getFileName() == null ? "" : file.getFileName().toString().toLowerCase(Locale.ROOT);
    for (String ext : SUPPORTED_EXTS) {
      if (name.endsWith(ext)) {
        return true;
      }
    }
    return false;
  }

  /** Appends tracks inspected through {@code engine}, marking missing/corrupt items gracefully. */
  public int addPaths(List<Path> paths, AudioEngine engine) {
    Objects.requireNonNull(paths, "paths");
    Objects.requireNonNull(engine, "engine");
    int added = 0;
    for (Path path : paths) {
      tracks.add(inspectOrMarkError(path, engine, null, 0L));
      added++;
    }
    return added;
  }

  /** Replaces playlist entries from parsed M3U tracks, probing duration/readability cleanly. */
  public void replaceWithProbed(List<Track> parsedTracks, AudioEngine engine) {
    Objects.requireNonNull(parsedTracks, "parsedTracks");
    Objects.requireNonNull(engine, "engine");
    tracks.clear();
    for (Track item : parsedTracks) {
      tracks.add(inspectOrMarkError(item.path(), engine, item.title(), item.durationMs()));
    }
  }

  /** Removes track at {@code index} cleanly. */
  public Track remove(int index) {
    if (index < 0 || index >= tracks.size()) {
      throw new MusicException("Invalid track index to remove: " + index);
    }
    return tracks.remove(index);
  }

  /** Moves track from {@code fromIndex} to {@code toIndex} (e.g. after drag reorder). */
  public void move(int fromIndex, int toIndex) {
    if (fromIndex < 0 || fromIndex >= tracks.size() || toIndex < 0 || toIndex >= tracks.size()) {
      throw new MusicException("Move indices out of bounds");
    }
    if (fromIndex == toIndex) {
      return;
    }
    Track moved = tracks.remove(fromIndex);
    tracks.add(toIndex, moved);
  }

  /** Marks track at {@code index} as missing/corrupt while keeping it visible in the playlist. */
  public void markError(int index, String reason) {
    if (index >= 0 && index < tracks.size()) {
      tracks.set(index, tracks.get(index).markedError(reason));
    }
  }

  /** Returns immutable snapshot of current playlist items. */
  public List<Track> snapshot() {
    return List.copyOf(tracks);
  }

  /** Returns current track count. */
  public int size() {
    return tracks.size();
  }

  /** Returns {@code true} when playlist contains zero tracks. */
  public boolean isEmpty() {
    return tracks.isEmpty();
  }

  /** Returns track at {@code index}. */
  public Track get(int index) {
    return tracks.get(index);
  }

  private static Track inspectOrMarkError(
      Path path, AudioEngine engine, String fallbackTitle, long fallbackDurationMs) {
    try {
      AudioEngine.AudioInfo info = engine.inspectFile(path);
      String title =
          info.title() != null && !info.title().isBlank() ? info.title() : fallbackTitle;
      long duration = info.durationMs() > 0 ? info.durationMs() : fallbackDurationMs;
      return new Track(path, title, duration, Track.Status.READY, "");
    } catch (MusicException ex) {
      return new Track(
          path,
          fallbackTitle,
          fallbackDurationMs,
          Track.Status.MISSING_OR_CORRUPT,
          ex.getMessage());
    }
  }
}
