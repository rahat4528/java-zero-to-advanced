package dev.javaprojects.madlibs;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Renders completed Mad Libs stories and saves them to disk. */
public final class Renderer {
  private static final DateTimeFormatter FILE_TS =
      DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss").withZone(java.time.ZoneOffset.UTC);

  private Renderer() {}

  /** Renders {@code template} using {@code answers}, rejecting missing or blank answers. */
  public static String render(Template template, Map<String, String> answers) {
    Objects.requireNonNull(template, "template must not be null");
    Objects.requireNonNull(answers, "answers must not be null");

    StringBuilder sb = new StringBuilder();
    for (Token token : template.tokens()) {
      if (token instanceof Token.TextToken text) {
        sb.append(text.text());
      } else if (token instanceof Token.PlaceholderToken ph) {
        String val = answers.get(ph.slotKey());
        if (val == null || val.trim().isEmpty()) {
          throw new TemplateParseException(
              "Answer for placeholder '{" + ph.rawName() + "}' cannot be empty");
        }
        sb.append(val.trim());
      }
    }
    return sb.toString();
  }

  /** Validates that a single user answer is non-blank. */
  public static String validateAnswer(String rawAnswer) {
    if (rawAnswer == null || rawAnswer.trim().isEmpty()) {
      throw new TemplateParseException("Answer cannot be empty");
    }
    return rawAnswer.trim();
  }

  /** Saves a rendered story into {@code storiesDir} with a sanitized filename. */
  public static Path saveStory(
      Path storiesDir, String templateName, String storyText, Instant timestamp)
      throws IOException {
    Objects.requireNonNull(storiesDir, "storiesDir must not be null");
    Objects.requireNonNull(templateName, "templateName must not be null");
    Objects.requireNonNull(storyText, "storyText must not be null");
    Objects.requireNonNull(timestamp, "timestamp must not be null");

    Files.createDirectories(storiesDir);
    String base = templateName.replaceAll("[^A-Za-z0-9_-]+", "_").replaceAll("^_+|_+$", "");
    if (base.isEmpty()) {
      base = "story";
    }
    Path file = storiesDir.resolve(base + "_" + FILE_TS.format(timestamp) + ".txt");
    Files.writeString(file, storyText, StandardCharsets.UTF_8);
    return file;
  }
}
