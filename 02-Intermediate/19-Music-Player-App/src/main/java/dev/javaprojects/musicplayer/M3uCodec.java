package dev.javaprojects.musicplayer;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * UTF-8 M3U8 playlist reader and writer storing paths relative to the playlist directory whenever
 * feasible cleanly.
 */
public final class M3uCodec {
  private M3uCodec() {}

  /** Writes {@code tracks} to {@code playlistFile} using UTF-8 {@code #EXTM3U} relative paths. */
  public static void saveM3u8(Path playlistFile, List<Track> tracks) {
    Objects.requireNonNull(playlistFile, "playlistFile");
    Objects.requireNonNull(tracks, "tracks");
    Path normalizedPlaylist = playlistFile.toAbsolutePath().normalize();
    Path baseDir = normalizedPlaylist.getParent();
    if (baseDir == null) {
      baseDir = Path.of(".").toAbsolutePath().normalize();
    }
    final StringBuilder sb = new StringBuilder("#EXTM3U\n");
    for (Track track : tracks) {
      long seconds = track.durationMs() / 1000L;
      sb.append("#EXTINF:").append(seconds).append(',').append(track.title()).append('\n');
      String ref;
      try {
        ref = baseDir.relativize(track.path().toAbsolutePath().normalize()).toString();
      } catch (IllegalArgumentException ex) {
        ref = track.path().toAbsolutePath().normalize().toString();
      }
      sb.append(ref.replace('\\', '/')).append('\n');
    }
    try {
      Files.createDirectories(baseDir);
      Files.writeString(normalizedPlaylist, sb.toString(), StandardCharsets.UTF_8);
    } catch (IOException ex) {
      throw new MusicException("Failed saving M3U8 playlist: " + playlistFile, ex);
    }
  }

  /** Reads a UTF-8 {@code .m3u8} or {@code .m3u} playlist resolving relative paths cleanly. */
  public static List<Track> loadM3u8(Path playlistFile) {
    Objects.requireNonNull(playlistFile, "playlistFile");
    Path normalizedPlaylist = playlistFile.toAbsolutePath().normalize();
    Path baseDir = normalizedPlaylist.getParent();
    if (baseDir == null) {
      baseDir = Path.of(".").toAbsolutePath().normalize();
    }
    final List<String> lines;
    try {
      lines = Files.readAllLines(normalizedPlaylist, StandardCharsets.UTF_8);
    } catch (IOException ex) {
      throw new MusicException("Failed reading playlist: " + playlistFile, ex);
    }

    final List<Track> result = new ArrayList<>();
    String pendingTitle = null;
    long pendingDurationMs = 0L;

    for (String rawLine : lines) {
      String line = rawLine.trim();
      if (line.isEmpty()) {
        continue;
      }
      if (line.startsWith("\uFEFF")) {
        line = line.substring(1).trim();
      }
      if ("#EXTM3U".equalsIgnoreCase(line)) {
        continue;
      }
      if (line.startsWith("#EXTINF:")) {
        String body = line.substring("#EXTINF:".length());
        int comma = body.indexOf(',');
        if (comma >= 0) {
          String secsText = body.substring(0, comma).trim();
          pendingTitle = body.substring(comma + 1).trim();
          try {
            long secs = Long.parseLong(secsText);
            pendingDurationMs = Math.max(0L, secs * 1000L);
          } catch (NumberFormatException ignored) {
            pendingDurationMs = 0L;
          }
        }
        continue;
      }
      if (line.startsWith("#")) {
        continue;
      }
      Path entryPath = Path.of(line);
      Path resolved = entryPath.isAbsolute() ? entryPath : baseDir.resolve(entryPath);
      result.add(
          new Track(
              resolved.normalize(),
              pendingTitle,
              pendingDurationMs,
              Track.Status.READY,
              ""));
      pendingTitle = null;
      pendingDurationMs = 0L;
    }
    return List.copyOf(result);
  }
}
