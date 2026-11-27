package dev.javaprojects.quiztimer;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Loads and validates bundled or custom JSON question banks cleanly. */
public final class QuestionRepository {
  private static final ObjectMapper MAPPER = new ObjectMapper();

  private QuestionRepository() {}

  /** Loads all 40 bundled questions from classpath resource {@code /questions.json}. */
  public static List<Question> loadBundled() {
    try (InputStream in = QuestionRepository.class.getResourceAsStream("/questions.json")) {
      if (in == null) {
        throw new QuizException("Missing bundled resource /questions.json");
      }
      String json = new String(in.readAllBytes(), StandardCharsets.UTF_8);
      return parseJson(json);
    } catch (IOException ex) {
      throw new QuizException("Failed reading bundled /questions.json", ex);
    }
  }

  /** Parses and validates a JSON array of questions. */
  public static List<Question> parseJson(String json) {
    if (json == null || json.isBlank()) {
      throw new QuizException("Questions JSON must not be empty");
    }
    try {
      JsonNode root = MAPPER.readTree(json);
      if (root == null || !root.isArray() || root.isEmpty()) {
        throw new QuizException("Questions JSON must be a non-empty array");
      }
      List<Question> out = new ArrayList<>(root.size());
      Set<String> seenIds = new HashSet<>();
      for (JsonNode item : root) {
        String id = reqText(item, "id");
        if (!seenIds.add(id)) {
          throw new QuizException("Duplicate question id: " + id);
        }
        final String category = reqText(item, "category");
        final String difficulty = reqText(item, "difficulty");
        final String prompt = reqText(item, "prompt");
        JsonNode optsNode = item.get("options");
        if (optsNode == null || !optsNode.isArray() || optsNode.size() != 4) {
          throw new QuizException("Question options must be a 4-element array: " + id);
        }
        List<String> opts = new ArrayList<>(4);
        for (JsonNode o : optsNode) {
          opts.add(o.asText(""));
        }
        JsonNode ansNode = item.get("correctIndex");
        if (ansNode == null || !ansNode.isIntegralNumber()) {
          throw new QuizException("Missing integer correctIndex for question: " + id);
        }
        out.add(new Question(id, category, difficulty, prompt, opts, ansNode.asInt()));
      }
      return List.copyOf(out);
    } catch (JsonProcessingException ex) {
      throw new QuizException("Malformed questions JSON: " + ex.getMessage(), ex);
    }
  }

  /** Filters questions matching optional category (`All`) and difficulty (`ALL`) selectors. */
  public static List<Question> filter(
      List<Question> all, String category, String difficulty) {
    String catFilter = category == null ? "ALL" : category.trim().toUpperCase(Locale.ROOT);
    String diffFilter = difficulty == null ? "ALL" : difficulty.trim().toUpperCase(Locale.ROOT);
    return all.stream()
        .filter(
            q -> "ALL".equals(catFilter) || q.category().toUpperCase(Locale.ROOT).equals(catFilter))
        .filter(
            q ->
                "ALL".equals(diffFilter)
                    || q.difficulty().toUpperCase(Locale.ROOT).equals(diffFilter))
        .toList();
  }

  private static String reqText(JsonNode node, String field) {
    JsonNode child = node.get(field);
    if (child == null || !child.isTextual() || child.asText().isBlank()) {
      throw new QuizException("Missing or blank field '" + field + "' in question JSON");
    }
    return child.asText();
  }
}
