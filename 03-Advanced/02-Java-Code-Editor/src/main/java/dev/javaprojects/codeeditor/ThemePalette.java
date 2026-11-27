package dev.javaprojects.codeeditor;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.awt.Color;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/** Color palette loaded from bundled JSON theme files ({@code light.json} / {@code dark.json}). */
public record ThemePalette(
    String name,
    Color background,
    Color foreground,
    Color caret,
    Color currentLine,
    Color gutterBg,
    Color gutterFg,
    Color keyword,
    Color type,
    Color string,
    Color textBlock,
    Color comment,
    Color number,
    Color bracketMatch) {
  private static final ObjectMapper MAPPER = new ObjectMapper();

  /** Loads bundled {@code light} or {@code dark} theme JSON from classpath. */
  public static ThemePalette loadBundled(String themeName) {
    String file = "dark".equalsIgnoreCase(themeName) ? "/themes/dark.json" : "/themes/light.json";
    try (InputStream in = ThemePalette.class.getResourceAsStream(file)) {
      if (in == null) {
        throw new EditorException("Missing bundled theme resource: " + file);
      }
      return parseJson(new String(in.readAllBytes(), StandardCharsets.UTF_8));
    } catch (IOException ex) {
      throw new EditorException("Failed loading theme: " + file, ex);
    }
  }

  /** Parses and validates hex color theme JSON. */
  public static ThemePalette parseJson(String json) {
    try {
      JsonNode root = MAPPER.readTree(json);
      return new ThemePalette(
          root.path("name").asText("light"),
          hex(root, "background"),
          hex(root, "foreground"),
          hex(root, "caret"),
          hex(root, "currentLine"),
          hex(root, "gutterBg"),
          hex(root, "gutterFg"),
          hex(root, "keyword"),
          hex(root, "type"),
          hex(root, "string"),
          hex(root, "textBlock"),
          hex(root, "comment"),
          hex(root, "number"),
          hex(root, "bracketMatch"));
    } catch (IOException | IllegalArgumentException ex) {
      throw new EditorException("Invalid theme JSON: " + ex.getMessage(), ex);
    }
  }

  /** Resolves Swing color for a given lexical {@link Tokenizer.TokenKind}. */
  public Color colorFor(Tokenizer.TokenKind kind) {
    return switch (kind) {
      case KEYWORD -> keyword;
      case TYPE -> type;
      case COMMENT -> comment;
      case STRING, CHAR -> string;
      case TEXT_BLOCK -> textBlock;
      case NUMBER -> number;
      case PLAIN -> foreground;
    };
  }

  private static Color hex(JsonNode root, String key) {
    String raw = root.path(key).asText("");
    if (!raw.startsWith("#") || raw.length() != 7) {
      throw new EditorException("Invalid #RRGGBB color for '" + key + "': " + raw);
    }
    return Color.decode(raw);
  }
}
