package dev.javaprojects.musicplayer;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;

/**
 * Generates synthetic WAV files purely in memory/code so tests and {@code --demo} never commit
 * binary audio assets.
 */
public final class WavFactory {
  private WavFactory() {}

  /** Writes a valid 16-bit signed mono PCM WAV sine tone of {@code durationMs} to {@code target}. */
  public static Path writeSineWav(Path target, int frequencyHz, int durationMs) {
    Objects.requireNonNull(target, "target");
    float sampleRate = 44100.0f;
    int totalFrames = Math.max(1, Math.round(sampleRate * durationMs / 1000.0f));
    byte[] pcm = new byte[totalFrames * 2];
    for (int frame = 0; frame < totalFrames; frame++) {
      double angle = 2.0 * Math.PI * frequencyHz * frame / sampleRate;
      short sample = (short) (Math.sin(angle) * 0.35 * Short.MAX_VALUE);
      pcm[frame * 2] = (byte) (sample & 0xFF);
      pcm[frame * 2 + 1] = (byte) ((sample >> 8) & 0xFF);
    }
    AudioFormat format = new AudioFormat(sampleRate, 16, 1, true, false);
    try {
      Path parent = target.toAbsolutePath().normalize().getParent();
      if (parent != null) {
        Files.createDirectories(parent);
      }
      try (AudioInputStream stream =
          new AudioInputStream(new ByteArrayInputStream(pcm), format, totalFrames)) {
        AudioSystem.write(stream, AudioFileFormat.Type.WAVE, target.toFile());
      }
      return target;
    } catch (IOException ex) {
      throw new MusicException("Failed generating WAV file: " + target, ex);
    }
  }
}
