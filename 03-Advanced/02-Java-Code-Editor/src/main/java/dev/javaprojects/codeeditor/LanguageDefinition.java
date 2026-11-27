package dev.javaprojects.codeeditor;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Validated syntax language grammar loaded from JSON ({@code java.json}, {@code cpp.json},
 * {@code python.json}, or custom files) without Swing dependencies.
 */
public record LanguageDefinition(
    String name,
    List<String> extensions,
    Set<String> keywords,
    Set<String> types,
    String lineComment,
    String blockCommentStart,
    String blockCommentEnd,
    String textBlockDelimiter,
    String stringDelimiter,
    String charDelimiter,
    Pattern numberPattern) {
  private static final ObjectMapper MAPPER = new ObjectMapper();

  /** Validates defensive copies and delimiter pairs. */
  public LanguageDefinition {
    if (name == null || name.isBlank()) {
      throw new EditorException("Language name must not be blank");
    }
    extensions = extensions == null ? List.of() : List.copyOf(extensions);
    keywords = keywords == null ? Set.of() : Set.copyOf(keywords);
    types = types == null ? Set.of() : Set.copyOf(types);
    lineComment = lineComment == null ? "" : lineComment;
    blockCommentStart = blockCommentStart == null ? "" : blockCommentStart;
    blockCommentEnd = blockCommentEnd == null ? "" : blockCommentEnd;
    if (!blockCommentStart.isEmpty() && blockCommentEnd.isEmpty()) {
      throw new EditorException("blockCommentEnd required when blockCommentStart is set");
    }
    textBlockDelimiter = textBlockDelimiter == null ? "" : textBlockDelimiter;
    stringDelimiter = stringDelimiter == null ? "\"" : stringDelimiter;
    charDelimiter = charDelimiter == null ? "'" : charDelimiter;
  }

  /** Parses and validates a language JSON payload cleanly. */
  public static LanguageDefinition parseJson(String json) {
    if (json == null || json.isBlank()) {
      throw new EditorException("Language JSON must not be empty");
    }
    try {
      JsonNode root = MAPPER.readTree(json);
      if (root == null || !root.isObject()) {
        throw new EditorException("Language definition must be a JSON object");
      }
      String name = reqText(root, "name");
      List<String> extensions = readStringList(root, "extensions", true);
      Set<String> keywords = new HashSet<>(readStringList(root, "keywords", true));
      Set<String> types = new HashSet<>(readStringList(root, "types", false));
      String lineComment = optText(root, "lineComment", "");
      String blockStart = optText(root, "blockCommentStart", "");
      String blockEnd = optText(root, "blockCommentEnd", "");
      String textBlock = optText(root, "textBlockDelimiter", "");
      String strDelim = reqNonEmptyText(root, "stringDelimiter");
      String charDelim = optText(root, "charDelimiter", "");
      String numRegex = optText(root, "numberPattern", "\\b[0-9]+\\b");

      Pattern compiledNum;
      try {
        compiledNum = Pattern.compile(numRegex);
      } catch (PatternSyntaxException ex) {
        throw new EditorException("Invalid numberPattern regex in language '" + name + "'", ex);
      }

      return new LanguageDefinition(
          name,
          extensions,
          keywords,
          types,
          lineComment,
          blockStart,
          blockEnd,
          textBlock,
          strDelim,
          charDelim,
          compiledNum);
    } catch (IOException ex) {
      throw new EditorException("Malformed language JSON: " + ex.getMessage(), ex);
    }
  }

  /** Loads bundled default language definitions ({@code java}, {@code cpp}, {@code python}). */
  public static List<LanguageDefinition> loadBundledAll() {
    return List.of(
        loadResource("/languages/java.json"),
        loadResource("/languages/cpp.json"),
        loadResource("/languages/python.json"));
  }

  /** Resolves best matching language definition by filename extension, defaulting to Java. */
  public static LanguageDefinition detectForFile(
      Path file, List<LanguageDefinition> languages) {
    if (file != null && file.getFileName() != null) {
      String lowerName = file.getFileName().toString().toLowerCase(Locale.ROOT);
      for (LanguageDefinition lang : languages) {
        for (String ext : lang.extensions()) {
          if (lowerName.endsWith(ext.toLowerCase(Locale.ROOT))) {
            return lang;
          }
        }
      }
    }
    return languages.get(0);
  }

  private static LanguageDefinition loadResource(String resourcePath) {
    try (InputStream in = LanguageDefinition.class.getResourceAsStream(resourcePath)) {
      if (in == null) {
        throw new EditorException("Missing bundled language resource: " + resourcePath);
      }
      return parseJson(new String(in.readAllBytes(), StandardCharsets.UTF_8));
    } catch (IOException ex) {
      throw new EditorException("Failed loading resource: " + resourcePath, ex);
    }
  }

  private static String reqText(JsonNode root, String field) {
    JsonNode node = root.get(field);
    if (node == null || !node.isTextual() || node.asText().isBlank()) {
      throw new EditorException("Missing or blank required language field: " + field);
    }
    return node.asText().trim();
  }

  private static String reqNonEmptyText(JsonNode root, String field) {
    JsonNode node = root.get(field);
    if (node == null || !node.isTextual() || node.asText().isEmpty()) {
      throw new EditorException("Missing or empty required language field: " + field);
    }
    return node.asText();
  }

  private static String optText(JsonNode root, String field, String fallback) {
    JsonNode node = root.get(field);
    return node != null && node.isTextual() ? node.asText() : fallback;
  }

  private static List<String> readStringList(JsonNode root, String field, boolean required) {
    JsonNode node = root.get(field);
    if (node == null || !node.isArray()) {
      if (required) {
        throw new EditorException("Language field must be a JSON array: " + field);
      }
      return List.of();
    }
    return java.util.stream.StreamSupport.stream(node.spliterator(), false)
        .filter(JsonNode::isTextual)
        .map(JsonNode::asText)
        .toList();
  }
}
