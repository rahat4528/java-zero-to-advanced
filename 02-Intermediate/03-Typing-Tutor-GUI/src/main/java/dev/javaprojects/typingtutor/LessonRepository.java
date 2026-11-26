package dev.javaprojects.typingtutor;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

/** Loads and validates typing lesson JSON files from classpath resources or a folder. */
public final class LessonRepository {
  private static final List<String> BUNDLED_FILES =
      List.of(
          "/lessons/01_home_row.json",
          "/lessons/02_top_row.json",
          "/lessons/03_bottom_row.json",
          "/lessons/04_numbers.json",
          "/lessons/05_punctuation.json",
          "/lessons/06_words.json",
          "/lessons/07_sentences.json");

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private LessonRepository() {}

  /** Loads and validates all bundled classpath lessons. */
  public static List<Lesson> loadBundled() throws IOException {
    List<Lesson> lessons = new ArrayList<>();
    Set<String> seenIds = new HashSet<>();
    for (String resource : BUNDLED_FILES) {
      try (InputStream in = LessonRepository.class.getResourceAsStream(resource)) {
        if (in == null) {
          throw new TypingTutorException("Missing bundled lesson resource: " + resource);
        }
        String json = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        Lesson lesson = parseAndValidate(json, resource);
        if (!seenIds.add(lesson.id())) {
          throw new TypingTutorException("Duplicate lesson id: " + lesson.id());
        }
        lessons.add(lesson);
      }
    }
    return List.copyOf(lessons);
  }

  /** Loads and validates every {@code *.json} lesson file inside {@code dir}. */
  public static List<Lesson> loadFromDirectory(Path dir) throws IOException {
    Objects.requireNonNull(dir, "dir must not be null");
    if (!Files.isDirectory(dir)) {
      throw new TypingTutorException("Lessons directory does not exist: " + dir);
    }
    List<Path> files;
    try (Stream<Path> stream = Files.list(dir)) {
      files =
          stream
              .filter(p -> Files.isRegularFile(p) && p.getFileName().toString().endsWith(".json"))
              .sorted(Comparator.comparing(p -> p.getFileName().toString()))
              .toList();
    }
    if (files.isEmpty()) {
      throw new TypingTutorException("No .json lesson files found in " + dir);
    }
    List<Lesson> lessons = new ArrayList<>();
    Set<String> seenIds = new HashSet<>();
    for (Path file : files) {
      String json = Files.readString(file, StandardCharsets.UTF_8);
      Lesson lesson = parseAndValidate(json, file.getFileName().toString());
      if (!seenIds.add(lesson.id())) {
        throw new TypingTutorException("Duplicate lesson id: " + lesson.id());
      }
      lessons.add(lesson);
    }
    return List.copyOf(lessons);
  }

  /** Parses one lesson JSON document and validates all required fields. */
  public static Lesson parseAndValidate(String json, String sourceName) {
    Objects.requireNonNull(json, "json must not be null");
    try {
      JsonNode root = MAPPER.readTree(json);
      if (root == null || !root.isObject()) {
        throw new TypingTutorException("Lesson JSON must be an object in " + sourceName);
      }
      String id = requireTextField(root, "id", sourceName);
      String title = requireTextField(root, "title", sourceName);
      String category = requireTextField(root, "category", sourceName);
      JsonNode targetNode = root.get("targetWpm");
      if (targetNode == null || !targetNode.isIntegralNumber()) {
        throw new TypingTutorException("Missing or non-integer targetWpm in " + sourceName);
      }
      int targetWpm = targetNode.asInt();
      String text = requireTextField(root, "text", sourceName);
      return new Lesson(id, title, category, targetWpm, text);
    } catch (JsonProcessingException ex) {
      throw new TypingTutorException("Malformed lesson JSON in " + sourceName, ex);
    }
  }

  private static String requireTextField(JsonNode root, String field, String sourceName) {
    JsonNode node = root.get(field);
    if (node == null || !node.isTextual() || node.asText().isBlank()) {
      throw new TypingTutorException("Missing or blank field '" + field + "' in " + sourceName);
    }
    return node.asText();
  }
}
