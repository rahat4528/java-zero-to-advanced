package dev.javaprojects.alarmapp;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;

/** Abstraction over alarm chime playback so unit tests avoid blocking audio hardware. */
public interface AudioPlayer {
  /** Plays an alarm chime for at most {@code durationMs} milliseconds. */
  void playTone(int frequencyHz, int durationMs);

  /** No-op audio player used in headless/deterministic unit tests. */
  final class NullAudioPlayer implements AudioPlayer {
    @Override
    public void playTone(int frequencyHz, int durationMs) {
      // Intentionally silent for unit tests.
    }
  }

  /**
   * Procedurally synthesizes a smooth PCM sine chime via {@link SourceDataLine} with zero bundled
   * audio files.
   */
  final class SoundAudioPlayer implements AudioPlayer {
    private static final float SAMPLE_RATE = 44100.0f;

    @Override
    public void playTone(int frequencyHz, int durationMs) {
      byte[] pcm = generateSinePcm(frequencyHz, durationMs);
      AudioFormat format = new AudioFormat(SAMPLE_RATE, 16, 1, true, false);
      try (SourceDataLine line = AudioSystem.getSourceDataLine(format)) {
        line.open(format);
        line.start();
        line.write(pcm, 0, pcm.length);
        line.drain();
      } catch (LineUnavailableException | IllegalArgumentException ex) {
        System.getLogger(SoundAudioPlayer.class.getName())
            .log(System.Logger.Level.WARNING, "Audio output unavailable: " + ex.getMessage());
      }
    }

    /** Generates 16-bit little-endian signed mono PCM samples with linear fade-in/out envelope. */
    public static byte[] generateSinePcm(int frequencyHz, int durationMs) {
      int totalSamples = Math.max(1, (int) (SAMPLE_RATE * durationMs / 1000.0f));
      byte[] pcm = new byte[totalSamples * 2];
      int fadeSamples = Math.min(totalSamples / 10, 440);
      for (int index = 0; index < totalSamples; index++) {
        double angle = 2.0 * Math.PI * frequencyHz * index / SAMPLE_RATE;
        double envelope = 1.0;
        if (fadeSamples > 0 && index < fadeSamples) {
          envelope = (double) index / fadeSamples;
        } else if (fadeSamples > 0 && index > totalSamples - fadeSamples) {
          envelope = (double) (totalSamples - index) / fadeSamples;
        }
        short sample = (short) (Math.sin(angle) * 0.45 * envelope * Short.MAX_VALUE);
        pcm[index * 2] = (byte) (sample & 0xFF);
        pcm[index * 2 + 1] = (byte) ((sample >> 8) & 0xFF);
      }
      return pcm;
    }
  }
}
