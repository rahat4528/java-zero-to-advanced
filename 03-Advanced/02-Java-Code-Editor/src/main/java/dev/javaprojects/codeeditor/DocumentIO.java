package dev.javaprojects.codeeditor;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/**
 * UTF-8 file I/O detecting and preserving BOM ({@code EF BB BF}) and line endings ({@code CRLF} vs
 * {@code LF}) cleanly across load and save cycles.
 */
public final class DocumentIO {
  /** Line ending convention preserved across file saves. */
  public enum EolStyle {
    LF("\n"),
    CRLF("\r\n");

    private final String separator;

    EolStyle(String separator) {
      this.separator = separator;
    }

    /** Line separator characters written back to disk. */
    public String separator() {
      return separator;
    }
  }

  /** Loaded document snapshot carrying LF-normalized editor text plus original BOM and EOL style. */
  public record LoadedDocument(
      String text, boolean hasUtf8Bom, EolStyle eolStyle, long byteLength) {}

  private static final byte[] UTF8_BOM = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};

  private DocumentIO() {}

  /** Reads {@code file}, strips optional UTF-8 BOM, detects CRLF vs LF, and normalizes to LF. */
  public static LoadedDocument load(Path file) {
    Objects.requireNonNull(file, "file");
    try {
      byte[] rawBytes = Files.readAllBytes(file);
      boolean hasBom =
          rawBytes.length >= 3
              && rawBytes[0] == UTF8_BOM[0]
              && rawBytes[1] == UTF8_BOM[1]
              && rawBytes[2] == UTF8_BOM[2];
      int offset = hasBom ? 3 : 0;
      String decoded =
          new String(rawBytes, offset, rawBytes.length - offset, StandardCharsets.UTF_8);
      EolStyle eol = decoded.contains("\r\n") ? EolStyle.CRLF : EolStyle.LF;
      String normalized = decoded.replace("\r\n", "\n").replace("\r", "\n");
      return new LoadedDocument(normalized, hasBom, eol, rawBytes.length);
    } catch (IOException ex) {
      throw new EditorException("Failed loading file '" + file + "': " + ex.getMessage(), ex);
    }
  }

  /** Saves {@code editorText} restoring original BOM and CRLF/LF endings cleanly. */
  public static void save(Path file, String editorText, boolean writeUtf8Bom, EolStyle eolStyle) {
    Objects.requireNonNull(file, "file");
    Objects.requireNonNull(editorText, "editorText");
    Objects.requireNonNull(eolStyle, "eolStyle");
    String lfOnly = editorText.replace("\r\n", "\n").replace("\r", "\n");
    String outputText =
        eolStyle == EolStyle.CRLF ? lfOnly.replace("\n", "\r\n") : lfOnly;
    byte[] body = outputText.getBytes(StandardCharsets.UTF_8);
    byte[] payload;
    if (writeUtf8Bom) {
      payload = new byte[UTF8_BOM.length + body.length];
      System.arraycopy(UTF8_BOM, 0, payload, 0, UTF8_BOM.length);
      System.arraycopy(body, 0, payload, UTF8_BOM.length, body.length);
    } else {
      payload = body;
    }
    try {
      Path parent = file.toAbsolutePath().normalize().getParent();
      if (parent != null) {
        Files.createDirectories(parent);
      }
      Files.write(file, payload);
    } catch (IOException ex) {
      throw new EditorException("Failed saving file '" + file + "': " + ex.getMessage(), ex);
    }
  }
}
