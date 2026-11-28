package dev.javaprojects.digitalsignature;

import java.io.BufferedReader;
import java.io.Console;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Objects;

/** Reads passphrases safely into mutable {@code char[]} buffers and zeroes secrets after use. */
public final class PassphraseReader {
  private PassphraseReader() {}

  /** Zeroes a mutable passphrase buffer cleanly. */
  public static void zero(char[] passphrase) {
    if (passphrase != null) {
      Arrays.fill(passphrase, '\0');
    }
  }

  /**
   * Reads a passphrase from interactive console (masked), passphrase file, or piped stdin fallback.
   */
  public static char[] read(Path passphraseFile, String prompt) {
    if (passphraseFile != null) {
      try {
        String text = Files.readString(passphraseFile, StandardCharsets.UTF_8);
        String stripped = stripTrailingNewline(text);
        if (stripped.isEmpty()) {
          throw new SigToolException(1, "Passphrase file is empty: " + passphraseFile);
        }
        return stripped.toCharArray();
      } catch (IOException ex) {
        throw new SigToolException(1, "Cannot read passphrase file: " + passphraseFile, ex);
      }
    }

    Console console = System.console();
    if (console != null) {
      char[] entered = console.readPassword("%s", prompt);
      if (entered == null || entered.length == 0) {
        throw new SigToolException(1, "Passphrase cannot be empty.");
      }
      return entered;
    }

    try {
      BufferedReader reader =
          new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
      String line = reader.readLine();
      if (line == null || line.isEmpty()) {
        throw new SigToolException(1, "No passphrase supplied on interactive console or stdin.");
      }
      return line.toCharArray();
    } catch (IOException ex) {
      throw new SigToolException(1, "Failed reading passphrase from stdin", ex);
    }
  }

  /** Parses single passphrase line safely when reading from an arbitrary UTF-8 reader. */
  static char[] fromSingleLine(String text) {
    Objects.requireNonNull(text, "text");
    String clean = stripTrailingNewline(text);
    if (clean.isEmpty()) {
      throw new SigToolException(1, "Passphrase cannot be empty.");
    }
    return clean.toCharArray();
  }

  private static String stripTrailingNewline(String s) {
    if (s.endsWith("\r\n")) {
      return s.substring(0, s.length() - 2);
    }
    if (s.endsWith("\n") || s.endsWith("\r")) {
      return s.substring(0, s.length() - 1);
    }
    return s;
  }
}
