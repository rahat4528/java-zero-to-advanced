package dev.javaprojects.gpstracker;

import java.io.IOException;
import java.util.Optional;

/** Pluggable source yielding raw NMEA 0183 sentences line by line. */
public interface PositionSource extends AutoCloseable {

  /** Descriptive human-readable source identifier. */
  String name();

  /** Reads next NMEA sentence or returns empty on EOF. */
  Optional<String> nextSentence() throws IOException;

  @Override
  void close() throws IOException;
}
