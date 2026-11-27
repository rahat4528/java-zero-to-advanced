package dev.javaprojects.musicplayer;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.function.Consumer;

/**
 * Coordinates {@link PlaylistModel}, {@link PlaybackQueue}, {@link AudioEngine}, and
 * {@link SessionStore} cleanly with zero Swing dependencies.
 */
public final class PlayerController implements AutoCloseable {
  /** Playback lifecycle states exposed to UI/CLI observers. */
  public enum State {
    STOPPED,
    PLAYING,
    PAUSED
  }

  private final PlaylistModel playlist;
  private final PlaybackQueue queue;
  private final AudioEngine audioEngine;
  private final SessionStore sessionStore;

  private State state = State.STOPPED;
  private long currentPositionMs;
  private double volume = 0.8;
  private boolean muted;
  private boolean closed;
  private Runnable changeListener = () -> {};
  private Consumer<String> statusListener = ignored -> {};

  /** Constructs a controller wiring playlist, queue rules, audio backend, and session store. */
  public PlayerController(
      PlaylistModel playlist,
      PlaybackQueue queue,
      AudioEngine audioEngine,
      SessionStore sessionStore) {
    this.playlist = Objects.requireNonNull(playlist, "playlist");
    this.queue = Objects.requireNonNull(queue, "queue");
    this.audioEngine = Objects.requireNonNull(audioEngine, "audioEngine");
    this.sessionStore = Objects.requireNonNull(sessionStore, "sessionStore");
  }

  /** Registers observers notified on state, position, or track changes. */
  public void setListeners(Runnable onChange, Consumer<String> onStatus) {
    this.changeListener = Objects.requireNonNull(onChange, "onChange");
    this.statusListener = Objects.requireNonNull(onStatus, "onStatus");
  }

  /** Appends individual files cleanly and updates queue track count. */
  public void addFiles(List<Path> files) {
    int added = playlist.addPaths(files, audioEngine);
    queue.onTracksAppended(added);
    changeListener.run();
  }

  /** Scans folder recursively for supported audio files and appends them to the playlist. */
  public int addFolder(Path folder) {
    List<Path> files = PlaylistModel.discoverAudioFiles(folder);
    int added = playlist.addPaths(files, audioEngine);
    queue.onTracksAppended(added);
    statusListener.accept("Added " + added + " file(s) from " + folder.getFileName());
    changeListener.run();
    return added;
  }

  /** Starts or resumes playback on active track (safe no-op on empty playlist). */
  public void togglePlayPause() {
    if (playlist.isEmpty()) {
      statusListener.accept("Playlist is empty.");
      return;
    }
    if (state == State.PLAYING) {
      audioEngine.pause();
      state = State.PAUSED;
      changeListener.run();
    } else if (state == State.PAUSED) {
      audioEngine.resume();
      state = State.PLAYING;
      changeListener.run();
    } else {
      int idx = queue.currentIndex() >= 0 ? queue.currentIndex() : 0;
      playTrackAt(idx, currentPositionMs);
    }
  }

  /** Plays track at {@code index}, automatically skipping corrupt or missing entries. */
  public void playTrack(int index) {
    playTrackAt(index, 0L);
  }

  private void playTrackAt(int startIndex, long startPosMs) {
    if (playlist.isEmpty()) {
      stop();
      return;
    }
    int attempts = 0;
    int candidate = Math.max(0, Math.min(startIndex, playlist.size() - 1));
    long seekPos = startPosMs;

    while (attempts < playlist.size()) {
      Track track = playlist.get(candidate);
      if (track.status() == Track.Status.READY) {
        queue.select(candidate);
        currentPositionMs = Math.max(0L, Math.min(seekPos, Math.max(0L, track.durationMs())));
        state = State.PLAYING;
        int playingIndex = candidate;
        audioEngine.play(
            track.path(),
            currentPositionMs,
            volume,
            muted,
            () -> onNaturalTrackEnd(playingIndex),
            pos -> {
              currentPositionMs = pos;
              changeListener.run();
            },
            err -> {
              playlist.markError(playingIndex, err);
              statusListener.accept("Skipped unreadable track: " + track.title());
              changeListener.run();
              advanceOnError();
            });
        changeListener.run();
        return;
      }
      statusListener.accept("Skipping invalid track: " + track.title());
      attempts++;
      OptionalInt nextOpt = queue.next(false);
      if (nextOpt.isEmpty()) {
        break;
      }
      candidate = nextOpt.getAsInt();
      seekPos = 0L;
    }
    stop();
    statusListener.accept("No playable tracks found in playlist.");
  }

  private void advanceOnError() {
    OptionalInt next = queue.next(false);
    if (next.isPresent() && hasAnyReadyTrack()) {
      playTrackAt(next.getAsInt(), 0L);
    } else {
      stop();
    }
  }

  private boolean hasAnyReadyTrack() {
    for (Track t : playlist.snapshot()) {
      if (t.status() == Track.Status.READY) {
        return true;
      }
    }
    return false;
  }

  private void onNaturalTrackEnd(int endedIndex) {
    if (queue.currentIndex() != endedIndex || state != State.PLAYING) {
      return;
    }
    OptionalInt next = queue.next(true);
    if (next.isPresent()) {
      playTrackAt(next.getAsInt(), 0L);
    } else {
      stop();
    }
  }

  /** Stops playback cleanly and resets track cursor position to zero. */
  public void stop() {
    audioEngine.stop();
    state = State.STOPPED;
    currentPositionMs = 0L;
    changeListener.run();
  }

  /** Skips to next track per queue rules, or stops at playlist end when repeat is OFF. */
  public void next() {
    if (playlist.isEmpty()) {
      return;
    }
    OptionalInt nextIdx = queue.next(false);
    if (nextIdx.isPresent()) {
      playTrackAt(nextIdx.getAsInt(), 0L);
    } else {
      stop();
    }
  }

  /** Returns to previous track per queue history/wrap rules. */
  public void previous() {
    if (playlist.isEmpty()) {
      return;
    }
    OptionalInt prevIdx = queue.previous();
    if (prevIdx.isPresent()) {
      playTrackAt(prevIdx.getAsInt(), 0L);
    }
  }

  /** Seeks active track to {@code positionMs} by reopening stream if playing or updating cursor. */
  public void seekMs(long positionMs) {
    Track current = currentTrack();
    if (current == null) {
      return;
    }
    long clamped = Math.max(0L, Math.min(positionMs, Math.max(0L, current.durationMs())));
    currentPositionMs = clamped;
    if (state == State.PLAYING) {
      playTrackAt(queue.currentIndex(), clamped);
    } else {
      changeListener.run();
    }
  }

  /** Shifts playback cursor by {@code deltaSeconds} (for Left/Right +-5 s shortcuts). */
  public void seekRelativeSeconds(int deltaSeconds) {
    seekMs(currentPositionMs + (deltaSeconds * 1000L));
  }

  /** Removes track at {@code index}, cleanly advancing or stopping if active track was removed. */
  public void removeTrack(int index) {
    playlist.remove(index);
    boolean removedCurrent = queue.onTrackRemoved(index);
    if (playlist.isEmpty()) {
      stop();
      return;
    }
    if (removedCurrent) {
      if (state == State.PLAYING) {
        playTrackAt(queue.currentIndex(), 0L);
      } else {
        currentPositionMs = 0L;
        audioEngine.stop();
        state = State.STOPPED;
      }
    }
    changeListener.run();
  }

  /** Reorders a playlist item and keeps active track index synchronized. */
  public void moveTrack(int fromIndex, int toIndex) {
    playlist.move(fromIndex, toIndex);
    queue.onTrackMoved(fromIndex, toIndex);
    changeListener.run();
  }

  /** Sets output volume (`0.0..1.0`). */
  public void setVolume(double nextVolume) {
    this.volume = Math.max(0.0, Math.min(1.0, nextVolume));
    audioEngine.setVolume(this.volume, this.muted);
    changeListener.run();
  }

  /** Toggles audio mute cleanly. */
  public void toggleMute() {
    this.muted = !this.muted;
    audioEngine.setVolume(this.volume, this.muted);
    changeListener.run();
  }

  /** Toggles shuffle mode cleanly. */
  public void setShuffle(boolean enabled) {
    queue.setShuffle(enabled);
    changeListener.run();
  }

  /** Cycles repeat mode cleanly: OFF -> ALL -> ONE -> OFF. */
  public PlaybackQueue.RepeatMode cycleRepeatMode() {
    PlaybackQueue.RepeatMode next =
        switch (queue.repeatMode()) {
          case OFF -> PlaybackQueue.RepeatMode.ALL;
          case ALL -> PlaybackQueue.RepeatMode.ONE;
          case ONE -> PlaybackQueue.RepeatMode.OFF;
        };
    queue.setRepeatMode(next);
    changeListener.run();
    return next;
  }

  /** Saves current playlist to UTF-8 {@code .m3u8}. */
  public void savePlaylist(Path m3uFile) {
    M3uCodec.saveM3u8(m3uFile, playlist.snapshot());
    statusListener.accept("Saved playlist: " + m3uFile.getFileName());
  }

  /** Loads tracks from UTF-8 {@code .m3u8} and resets playback cleanly. */
  public void loadPlaylist(Path m3uFile) {
    stop();
    List<Track> parsed = M3uCodec.loadM3u8(m3uFile);
    playlist.replaceWithProbed(parsed, audioEngine);
    queue.setTrackCount(playlist.size(), playlist.isEmpty() ? -1 : 0);
    statusListener.accept("Loaded " + playlist.size() + " track(s) from " + m3uFile.getFileName());
    changeListener.run();
  }

  /** Persists current session state to JSON cleanly. */
  public void saveSession() {
    List<String> paths = playlist.snapshot().stream().map(t -> t.path().toString()).toList();
    sessionStore.save(
        new SessionStore.SessionSnapshot(
            paths,
            queue.currentIndex(),
            currentPositionMs,
            volume,
            muted,
            queue.isShuffle(),
            queue.repeatMode()));
  }

  /** Restores previously persisted session settings and tracks cleanly without auto-playing. */
  public void restoreSession() {
    SessionStore.SessionSnapshot snap = sessionStore.loadOrDefault();
    this.volume = Math.max(0.0, Math.min(1.0, snap.volume()));
    this.muted = snap.muted();
    queue.setRepeatMode(snap.repeatMode());
    queue.setShuffle(snap.shuffle());
    if (!snap.trackPaths().isEmpty()) {
      List<Track> restored =
          snap.trackPaths().stream()
              .map(p -> new Track(Path.of(p), null, 0L, Track.Status.READY, ""))
              .toList();
      playlist.replaceWithProbed(restored, audioEngine);
      queue.setTrackCount(playlist.size(), snap.currentIndex());
      Track active = currentTrack();
      this.currentPositionMs =
          active == null
              ? 0L
              : Math.max(0L, Math.min(snap.positionMs(), Math.max(0L, active.durationMs())));
    }
    audioEngine.setVolume(volume, muted);
    changeListener.run();
  }

  /** Returns active track or {@code null} when playlist is empty. */
  public Track currentTrack() {
    int idx = queue.currentIndex();
    return idx >= 0 && idx < playlist.size() ? playlist.get(idx) : null;
  }

  /** Returns active 0-based track index or {@code -1}. */
  public int currentIndex() {
    return queue.currentIndex();
  }

  /** Returns current playback state. */
  public State state() {
    return state;
  }

  /** Returns current track position in milliseconds. */
  public long currentPositionMs() {
    return currentPositionMs;
  }

  /** Returns output volume (`0.0..1.0`). */
  public double volume() {
    return volume;
  }

  /** Returns mute flag. */
  public boolean isMuted() {
    return muted;
  }

  /** Returns shuffle flag. */
  public boolean isShuffle() {
    return queue.isShuffle();
  }

  /** Returns active repeat mode. */
  public PlaybackQueue.RepeatMode repeatMode() {
    return queue.repeatMode();
  }

  /** Returns immutable playlist snapshot. */
  public List<Track> tracks() {
    return playlist.snapshot();
  }

  @Override
  public synchronized void close() {
    if (closed) {
      return;
    }
    closed = true;
    saveSession();
    audioEngine.close();
  }
}
