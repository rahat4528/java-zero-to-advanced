package dev.javaprojects.aichatbot;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Mutable active chat session tracking optional system prompt, message history, model name,
 * context trimming, retry state, and JSON transcript serialization cleanly.
 */
public final class Conversation {
  /** Single conversation turn (`system`, `user`, or `assistant`). */
  public record ChatMessage(String role, String content) {
    /** Validates non-blank role and non-null content. */
    public ChatMessage {
      if (role == null || role.isBlank()) {
        throw new ChatbotException("Message role must not be blank");
      }
      content = content == null ? "" : content;
    }
  }

  /** JSON-serializable transcript snapshot saved/loaded by {@code /save} and {@code /load}. */
  public record TranscriptSnapshot(
      String model, String systemPrompt, List<ChatMessage> history) {
    /** Creates an unmodifiable defensive copy of saved messages. */
    public TranscriptSnapshot {
      model = model == null ? "gpt-4o-mini" : model;
      systemPrompt = systemPrompt == null ? "" : systemPrompt;
      history = history == null ? List.of() : List.copyOf(history);
    }
  }

  private static final ObjectMapper MAPPER =
      new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

  private String model;
  private String systemPrompt;
  private final List<ChatMessage> history = new ArrayList<>();

  /** Initializes an empty conversation configured with {@code model} and optional system prompt. */
  public Conversation(String model, String systemPrompt) {
    this.model = Objects.requireNonNull(model, "model");
    this.systemPrompt = systemPrompt == null ? "" : systemPrompt;
  }

  /** Clears turns (retaining active model/system prompt) for {@code /new}. */
  public void reset() {
    history.clear();
  }

  /** Updates active system instructions (`""` clears system turn). */
  public void setSystemPrompt(String nextPrompt) {
    this.systemPrompt = nextPrompt == null ? "" : nextPrompt.trim();
  }

  /** Updates model identifier for subsequent requests (`"/model ..."`). */
  public void setModel(String nextModel) {
    if (nextModel == null || nextModel.isBlank()) {
      throw new ChatbotException("Model name must not be blank");
    }
    this.model = nextModel.trim();
  }

  /** Appends a user turn cleanly. */
  public void addUserMessage(String content) {
    if (content == null || content.isBlank()) {
      throw new ChatbotException("User prompt must not be blank");
    }
    history.add(new ChatMessage("user", content.trim()));
  }

  /** Appends an assistant turn cleanly. */
  public void addAssistantMessage(String content) {
    history.add(new ChatMessage("assistant", content == null ? "" : content));
  }

  /** Removes final assistant turn (if any) and returns last user prompt for {@code /retry}. */
  public String prepareRetryLastUserPrompt() {
    if (!history.isEmpty() && "assistant".equalsIgnoreCase(history.get(history.size() - 1).role())) {
      history.remove(history.size() - 1);
    }
    if (history.isEmpty() || !"user".equalsIgnoreCase(history.get(history.size() - 1).role())) {
      throw new ChatbotException("No previous user message available to /retry");
    }
    return history.get(history.size() - 1).content();
  }

  /** Returns full turn sequence (system + history) trimmed within {@code maxTokens}. */
  public List<ChatMessage> buildPromptWindow(int maxTokens) {
    final List<ChatMessage> all = new ArrayList<>();
    if (!systemPrompt.isBlank()) {
      all.add(new ChatMessage("system", systemPrompt));
    }
    all.addAll(history);
    return TokenBudget.trimToBudget(all, maxTokens);
  }

  /** Estimates token footprint of the active window under {@code maxTokens}. */
  public int currentWindowTokens(int maxTokens) {
    return TokenBudget.estimateTotalTokens(buildPromptWindow(maxTokens));
  }

  /** Saves current model, system prompt, and conversation history to UTF-8 JSON. */
  public void saveJson(Path file) {
    Objects.requireNonNull(file, "file");
    try {
      Path parent = file.toAbsolutePath().normalize().getParent();
      if (parent != null) {
        Files.createDirectories(parent);
      }
      String json =
          MAPPER.writeValueAsString(new TranscriptSnapshot(model, systemPrompt, history));
      Files.writeString(file, json, StandardCharsets.UTF_8);
    } catch (IOException ex) {
      throw new ChatbotException("Failed saving transcript JSON: " + file, ex);
    }
  }

  /** Loads transcript JSON replacing active history cleanly. */
  public void loadJson(Path file) {
    Objects.requireNonNull(file, "file");
    try {
      String raw = Files.readString(file, StandardCharsets.UTF_8);
      TranscriptSnapshot snap = MAPPER.readValue(raw, TranscriptSnapshot.class);
      this.model = snap.model();
      this.systemPrompt = snap.systemPrompt();
      this.history.clear();
      this.history.addAll(snap.history());
    } catch (IOException ex) {
      throw new ChatbotException("Failed loading transcript JSON: " + file, ex);
    }
  }

  public String model() {
    return model;
  }

  public String systemPrompt() {
    return systemPrompt;
  }

  public List<ChatMessage> history() {
    return List.copyOf(history);
  }
}
