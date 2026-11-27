package dev.javaprojects.musicplayer;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import java.util.function.LongConsumer;
import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.FloatControl;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;
import javax.sound.sampled.UnsupportedAudioFileException;

/**
 * Abstraction over streaming audio playback and file inspection, enabling deterministic headless
 * tests ({@link NullAudioEngine}) alongside real {@link SourceDataLine} streaming
 * ({@link SoundAudioEngine}).
 */
public interface AudioEngine extends AutoCloseable {
  /** Metadata read from an audio file without playing sound. */
  record AudioInfo(long durationMs, String title) {}

  /** Inspects audio headers/streams to determine duration and optional embedded title. */
  AudioInfo inspectFile(Path file);

  /** Starts asynchronous streaming playback of {@code file} beginning at {@code startPositionMs}. */
  void play(
      Path file,
      long startPositionMs,
      double volume,
      boolean muted,
      Runnable onTrackEnded,
      LongConsumer onPositionChanged,
      Consumer<String> onPlaybackError);

  /** Pauses active playback without losing stream position. */
  void pause();

  /** Resumes paused playback cleanly. */
  void resume();

  /** Stops playback completely and releases audio resources. */
  void stop();

  /** Updates live output gain (`0.0..1.0`) and mute flag cleanly. */
  void setVolume(double volume, boolean muted);

  @Override
  void close();

  /** Reads track metadata using Java Sound SPI (`WAV`/`AIFF`/`AU` and optional `MP3`). */
  static AudioInfo probeAudioFile(Path file) {
    Objects.requireNonNull(file, "file");
    if (!Files.isRegularFile(file)) {
      throw new MusicException("Audio file not found: " + file);
    }
    try (InputStream raw = new BufferedInputStream(Files.newInputStream(file))) {
      AudioFileFormat fileFormat = AudioSystem.getAudioFileFormat(raw);
      Map<String, Object> props = fileFormat.properties();
      String title = null;
      Object titleProp = props.get("title");
      if (titleProp instanceof String str && !str.isBlank()) {
        title = str.trim();
      }
      long durationMs = 0L;
      Object durationProp = props.get("duration");
      if (durationProp instanceof Number num && num.longValue() > 0L) {
        durationMs = num.longValue() / 1000L;
      } else {
        AudioFormat fmt = fileFormat.getFormat();
        int frameLen = fileFormat.getFrameLength();
        if (frameLen > 0 && fmt.getFrameRate() > 0) {
          durationMs = Math.round((frameLen / (double) fmt.getFrameRate()) * 1000.0);
        }
      }
      return new AudioInfo(durationMs, title);
    } catch (UnsupportedAudioFileException | IOException ex) {
      throw new MusicException("Unsupported or corrupt audio file: " + file.getFileName(), ex);
    }
  }

  /** No-hardware test audio engine using real header probing for duration/validation. */
  final class NullAudioEngine implements AudioEngine {
    private boolean playing;
    private boolean paused;
    private Path currentFile;
    private long lastPositionMs;
    private double lastVolume = 0.8;
    private boolean lastMuted;

    @Override
    public AudioInfo inspectFile(Path file) {
      return probeAudioFile(file);
    }

    @Override
    public synchronized void play(
        Path file,
        long startPositionMs,
        double volume,
        boolean muted,
        Runnable onTrackEnded,
        LongConsumer onPositionChanged,
        Consumer<String> onPlaybackError) {
      try {
        probeAudioFile(file);
      } catch (MusicException ex) {
        onPlaybackError.accept(ex.getMessage());
        return;
      }
      this.currentFile = file;
      this.lastPositionMs = Math.max(0L, startPositionMs);
      this.lastVolume = volume;
      this.lastMuted = muted;
      this.playing = true;
      this.paused = false;
      onPositionChanged.accept(this.lastPositionMs);
    }

    @Override
    public synchronized void pause() {
      if (playing) {
        paused = true;
      }
    }

    @Override
    public synchronized void resume() {
      if (playing) {
        paused = false;
      }
    }

    @Override
    public synchronized void stop() {
      playing = false;
      paused = false;
      lastPositionMs = 0L;
    }

    @Override
    public synchronized void setVolume(double volume, boolean muted) {
      this.lastVolume = volume;
      this.lastMuted = muted;
    }

    @Override
    public void close() {
      stop();
    }

    /** Returns whether fake playback is currently active. */
    public synchronized boolean isPlaying() {
      return playing && !paused;
    }

    /** Returns whether fake playback is paused. */
    public synchronized boolean isPaused() {
      return paused;
    }

    /** Returns last file started cleanly. */
    public synchronized Path currentFile() {
      return currentFile;
    }

    /** Returns last volume configured (`0..1`). */
    public synchronized double lastVolume() {
      return lastVolume;
    }

    /** Returns last mute setting. */
    public synchronized boolean lastMuted() {
      return lastMuted;
    }
  }

  /** Streaming playback engine writing decoded 16-bit PCM frames to {@link SourceDataLine}. */
  final class SoundAudioEngine implements AudioEngine {
    private final ReentrantLock stateLock = new ReentrantLock();
    private final Condition pauseCond = stateLock.newCondition();

    private Thread workerThread;
    private volatile boolean stopRequested;
    private volatile boolean paused;
    private volatile double volume = 0.8;
    private volatile boolean muted;
    private volatile SourceDataLine activeLine;

    @Override
    public AudioInfo inspectFile(Path file) {
      return probeAudioFile(file);
    }

    @Override
    public void play(
        Path file,
        long startPositionMs,
        double initialVolume,
        boolean initialMuted,
        Runnable onTrackEnded,
        LongConsumer onPositionChanged,
        Consumer<String> onPlaybackError) {
      stop();
      this.volume = clampUnit(initialVolume);
      this.muted = initialMuted;
      this.paused = false;
      this.stopRequested = false;

      Thread nextWorker =
          new Thread(
              () ->
                  streamLoop(
                      file,
                      Math.max(0L, startPositionMs),
                      onTrackEnded,
                      onPositionChanged,
                      onPlaybackError),
              "music-playback");
      stateLock.lock();
      try {
        this.workerThread = nextWorker;
      } finally {
        stateLock.unlock();
      }
      nextWorker.start();
    }

    @Override
    public void pause() {
      stateLock.lock();
      try {
        paused = true;
      } finally {
        stateLock.unlock();
      }
    }

    @Override
    public void resume() {
      stateLock.lock();
      try {
        paused = false;
        pauseCond.signalAll();
      } finally {
        stateLock.unlock();
      }
    }

    @Override
    public void stop() {
      Thread toJoin;
      stateLock.lock();
      try {
        stopRequested = true;
        paused = false;
        pauseCond.signalAll();
        toJoin = workerThread;
        workerThread = null;
      } finally {
        stateLock.unlock();
      }
      SourceDataLine line = activeLine;
      if (line != null) {
        line.stop();
        line.close();
      }
      if (toJoin != null && toJoin != Thread.currentThread()) {
        try {
          toJoin.join(1000L);
        } catch (InterruptedException ex) {
          Thread.currentThread().interrupt();
        }
      }
    }

    @Override
    public void setVolume(double nextVolume, boolean nextMuted) {
      this.volume = clampUnit(nextVolume);
      this.muted = nextMuted;
      applyGain(activeLine, this.volume, this.muted);
    }

    @Override
    public void close() {
      stop();
    }

    private void streamLoop(
        Path file,
        long startPositionMs,
        Runnable onTrackEnded,
        LongConsumer onPositionChanged,
        Consumer<String> onPlaybackError) {
      try (InputStream buffered = new BufferedInputStream(Files.newInputStream(file));
          AudioInputStream rawStream = AudioSystem.getAudioInputStream(buffered)) {
        AudioFormat baseFormat = rawStream.getFormat();
        AudioFormat pcmFormat = toPcmSigned(baseFormat);
        try (AudioInputStream decoded =
            baseFormat.matches(pcmFormat)
                ? rawStream
                : AudioSystem.getAudioInputStream(pcmFormat, rawStream);
            SourceDataLine line = AudioSystem.getSourceDataLine(pcmFormat)) {
          activeLine = line;
          line.open(pcmFormat);
          applyGain(line, volume, muted);

          skipPcmFrames(decoded, pcmFormat, startPositionMs);
          long playedBytes =
              Math.round((startPositionMs / 1000.0) * pcmFormat.getFrameRate())
                  * pcmFormat.getFrameSize();
          line.start();

          byte[] buffer = new byte[8192];
          long lastReportMs = startPositionMs;
          onPositionChanged.accept(lastReportMs);
          boolean completedNaturally = true;

          while (!stopRequested) {
            waitWhilePaused();
            if (stopRequested) {
              completedNaturally = false;
              break;
            }
            int read = decoded.read(buffer, 0, buffer.length);
            if (read < 0) {
              break;
            }
            if (read > 0) {
              line.write(buffer, 0, read);
              playedBytes += read;
              double bytesPerSecond = pcmFormat.getFrameRate() * pcmFormat.getFrameSize();
              long posMs =
                  bytesPerSecond > 0
                      ? Math.round((playedBytes / bytesPerSecond) * 1000.0)
                      : 0L;
              if (posMs - lastReportMs >= 200L) {
                lastReportMs = posMs;
                onPositionChanged.accept(posMs);
              }
            }
          }
          if (completedNaturally && !stopRequested) {
            line.drain();
            onTrackEnded.run();
          }
        }
      } catch (UnsupportedAudioFileException
          | IOException
          | LineUnavailableException
          | MusicException ex) {
        if (!stopRequested) {
          onPlaybackError.accept(
              "Playback error for " + file.getFileName() + ": " + ex.getMessage());
        }
      } finally {
        activeLine = null;
      }
    }

    private void waitWhilePaused() {
      stateLock.lock();
      try {
        while (paused && !stopRequested) {
          pauseCond.await();
        }
      } catch (InterruptedException ex) {
        Thread.currentThread().interrupt();
        stopRequested = true;
      } finally {
        stateLock.unlock();
      }
    }

    private static AudioFormat toPcmSigned(AudioFormat base) {
      if (AudioFormat.Encoding.PCM_SIGNED.equals(base.getEncoding())
          && base.getSampleSizeInBits() == 16) {
        return base;
      }
      int channels = Math.max(1, base.getChannels());
      float sampleRate = base.getSampleRate() > 0 ? base.getSampleRate() : 44100.0f;
      return new AudioFormat(
          AudioFormat.Encoding.PCM_SIGNED,
          sampleRate,
          16,
          channels,
          channels * 2,
          sampleRate,
          false);
    }

    private void skipPcmFrames(AudioInputStream stream, AudioFormat pcm, long startMs)
        throws IOException {
      if (startMs <= 0 || pcm.getFrameRate() <= 0 || pcm.getFrameSize() <= 0) {
        return;
      }
      long bytesToSkip =
          Math.round((startMs / 1000.0) * pcm.getFrameRate()) * pcm.getFrameSize();
      byte[] discard = new byte[4096];
      long remaining = bytesToSkip;
      while (remaining > 0 && !stopRequested) {
        int toRead = (int) Math.min(discard.length, remaining);
        int n = stream.read(discard, 0, toRead);
        if (n < 0) {
          break;
        }
        remaining -= n;
      }
    }

    private static void applyGain(SourceDataLine line, double unitVolume, boolean isMuted) {
      if (line == null || !line.isOpen()) {
        return;
      }
      if (line.isControlSupported(FloatControl.Type.MASTER_GAIN)) {
        FloatControl gain = (FloatControl) line.getControl(FloatControl.Type.MASTER_GAIN);
        if (isMuted || unitVolume <= 0.001) {
          gain.setValue(gain.getMinimum());
        } else {
          float db = (float) (20.0 * Math.log10(clampUnit(unitVolume)));
          float clamped = Math.max(gain.getMinimum(), Math.min(gain.getMaximum(), db));
          gain.setValue(clamped);
        }
      }
    }

    private static double clampUnit(double value) {
      return Math.max(0.0, Math.min(1.0, value));
    }
  }
}
