package dev.javaprojects.aichatbot;

import java.util.Map;
import java.util.Objects;

/**
 * Runtime chatbot configuration resolved cleanly from environment variables without mutating or
 * leaking API credentials.
 */
public record Config(
    String apiKey,
    String baseUrl,
    String model,
    int maxContextTokens,
    int requestTimeoutSeconds,
    int maxRetries) {
  /** Validates numeric limits and normalizes trailing slashes cleanly. */
  public Config {
    apiKey = apiKey == null ? "" : apiKey.trim();
    baseUrl =
        baseUrl == null || baseUrl.isBlank()
            ? "https://api.openai.com/v1"
            : stripTrailingSlash(baseUrl.trim());
    model = model == null || model.isBlank() ? "gpt-4o-mini" : model.trim();
    if (maxContextTokens < 32) {
      throw new ChatbotException("LLM_MAX_TOKENS must be >= 32: " + maxContextTokens);
    }
    if (requestTimeoutSeconds < 1) {
      throw new ChatbotException("LLM_TIMEOUT_SECONDS must be >= 1: " + requestTimeoutSeconds);
    }
    if (maxRetries < 0) {
      throw new ChatbotException("maxRetries must be >= 0: " + maxRetries);
    }
  }

  /** Builds configuration from {@link System#getenv()}. */
  public static Config fromSystemEnv() {
    return fromEnvMap(System.getenv());
  }

  /** Builds configuration deterministically from an injected environment map. */
  public static Config fromEnvMap(Map<String, String> env) {
    Objects.requireNonNull(env, "env");
    String key = env.getOrDefault("LLM_API_KEY", "");
    String url = env.getOrDefault("LLM_BASE_URL", "https://api.openai.com/v1");
    String model = env.getOrDefault("LLM_MODEL", "gpt-4o-mini");
    int maxTokens = parsePositiveInt(env.get("LLM_MAX_TOKENS"), 4096, "LLM_MAX_TOKENS");
    int timeoutSec = parsePositiveInt(env.get("LLM_TIMEOUT_SECONDS"), 30, "LLM_TIMEOUT_SECONDS");
    return new Config(key, url, model, maxTokens, timeoutSec, 3);
  }

  /** Returns {@code true} when an API key is absent, selecting deterministic mock backend. */
  public boolean isMockMode() {
    return apiKey.isBlank();
  }

  private static int parsePositiveInt(String raw, int fallback, String name) {
    if (raw == null || raw.isBlank()) {
      return fallback;
    }
    try {
      return Integer.parseInt(raw.trim());
    } catch (NumberFormatException ex) {
      throw new ChatbotException("Invalid integer for " + name + ": " + raw, ex);
    }
  }

  private static String stripTrailingSlash(String url) {
    return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
  }

  @Override
  public String toString() {
    return "Config[apiKey="
        + SecretRedactor.maskKeyPreview(apiKey)
        + ", baseUrl="
        + baseUrl
        + ", model="
        + model
        + ", maxContextTokens="
        + maxContextTokens
        + "]";
  }
}
