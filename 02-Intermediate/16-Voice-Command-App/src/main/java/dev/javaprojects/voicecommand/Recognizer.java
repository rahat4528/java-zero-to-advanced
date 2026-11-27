package dev.javaprojects.voicecommand;

/** Abstraction over microphone/Vosk, scripted fake, and interactive text command sources. */
public interface Recognizer extends AutoCloseable {
  /** Single recognized utterance carrying transcript text, confidence {@code [0,1]}, and EOF. */
  record RecognitionResult(String text, double confidence, boolean endOfStream) {
    /** Convenience factory for a closed/end-of-stream marker. */
    public static RecognitionResult eof() {
      return new RecognitionResult("", 0.0, true);
    }
  }

  /** Blocks until the next phrase or end-of-stream arrives. */
  RecognitionResult nextCommand();

  @Override
  void close();
}
