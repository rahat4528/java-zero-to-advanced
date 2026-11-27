package dev.javaprojects.voicecommand;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.util.Objects;

/** Recognizer reading typed lines from stdin or a {@link Reader} with 1.0 confidence. */
public final class TextInputRecognizer implements Recognizer {
  private final BufferedReader reader;
  private final boolean closeReader;

  /** Wraps an existing character {@link Reader} for deterministic `--text` or unit-test input. */
  public TextInputRecognizer(Reader input, boolean closeReader) {
    Objects.requireNonNull(input, "input");
    this.reader = input instanceof BufferedReader br ? br : new BufferedReader(input);
    this.closeReader = closeReader;
  }

  @Override
  public RecognitionResult nextCommand() {
    try {
      String line = reader.readLine();
      if (line == null) {
        return RecognitionResult.eof();
      }
      return new RecognitionResult(line, 1.0, false);
    } catch (IOException ex) {
      throw new VoiceException("Failed reading text command input", ex);
    }
  }

  @Override
  public void close() {
    if (closeReader) {
      try {
        reader.close();
      } catch (IOException ex) {
        throw new VoiceException("Failed closing text input reader", ex);
      }
    }
  }
}
