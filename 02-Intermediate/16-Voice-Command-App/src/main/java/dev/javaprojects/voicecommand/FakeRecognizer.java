package dev.javaprojects.voicecommand;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Objects;
import java.util.Queue;

/** Deterministic in-memory recognizer used to test confidence filtering and command dispatch. */
public final class FakeRecognizer implements Recognizer {
  private final Queue<RecognitionResult> queue;
  private boolean closed;

  /** Creates a fake recognizer seeded with ordered recognition results. */
  public FakeRecognizer(List<RecognitionResult> inputs) {
    Objects.requireNonNull(inputs, "inputs");
    this.queue = new ArrayDeque<>(inputs);
  }

  @Override
  public RecognitionResult nextCommand() {
    if (closed || queue.isEmpty()) {
      return RecognitionResult.eof();
    }
    return queue.remove();
  }

  /** Returns whether {@link #close()} was called. */
  public boolean isClosed() {
    return closed;
  }

  @Override
  public void close() {
    closed = true;
  }
}
