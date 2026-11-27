package dev.javaprojects.aichatbot;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.LongConsumer;

/**
 * Streaming chat backend interface decoupling OpenAI-compatible HTTP SSE calls from the offline
 * mock implementation cleanly.
 */
public interface ChatBackend {
  /** Streams an assistant response cleanly token by token to {@code onDelta}. */
  String streamChat(
      List<Conversation.ChatMessage> window, String model, Consumer<String> onDelta);

  /** Requests immediate cancellation of any active in-flight completion request. */
  void cancelActive();

  /** Returns human-readable backend mode label (`HTTP` or `MOCK`). */
  String modeName();

  /** Deterministic zero-key mock backend streaming canned developer replies incrementally. */
  final class MockChatBackend implements ChatBackend {
    @Override
    public String streamChat(
        List<Conversation.ChatMessage> window, String model, Consumer<String> onDelta) {
      String lastPrompt =
          window.isEmpty() ? "" : window.get(window.size() - 1).content();
      String reply =
          "[MOCK:"
              + model
              + "] Echoing response for prompt ("
              + window.size()
              + " message(s) in context): "
              + lastPrompt;
      for (String token : reply.split("(?<=\\s)")) {
        onDelta.accept(token);
      }
      return reply;
    }

    @Override
    public void cancelActive() {}

    @Override
    public String modeName() {
      return "MOCK";
    }
  }

  /**
   * HTTP SSE chat backend with exponential backoff honoring numeric {@code Retry-After},
   * {@link CompletableFuture} cancellation, and mandatory secret redaction across logs.
   */
  final class HttpChatBackend implements ChatBackend {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final Config config;
    private final HttpTransport transport;
    private final Consumer<String> logSink;
    private final LongConsumer sleepMsHook;
    private final AtomicReference<CompletableFuture<?>> inFlight = new AtomicReference<>();

    /** Constructs an HTTP SSE backend using {@link Thread#sleep(long)} for backoff. */
    public HttpChatBackend(Config config, HttpTransport transport, Consumer<String> logSink) {
      this(config, transport, logSink, HttpChatBackend::defaultSleepMs);
    }

    /** Constructs an HTTP SSE backend with an injectable sleep hook for instant retry tests. */
    public HttpChatBackend(
        Config config,
        HttpTransport transport,
        Consumer<String> logSink,
        LongConsumer sleepMsHook) {
      this.config = Objects.requireNonNull(config, "config");
      this.transport = Objects.requireNonNull(transport, "transport");
      this.logSink = Objects.requireNonNull(logSink, "logSink");
      this.sleepMsHook = Objects.requireNonNull(sleepMsHook, "sleepMsHook");
    }

    /** Builds standard streaming Chat Completions request JSON safely via Jackson. */
    public static String buildRequestJson(
        List<Conversation.ChatMessage> window, String model) {
      ObjectNode root = MAPPER.createObjectNode();
      root.put("model", model);
      root.put("stream", true);
      ArrayNode msgs = root.putArray("messages");
      for (Conversation.ChatMessage msg : window) {
        ObjectNode item = msgs.addObject();
        item.put("role", msg.role());
        item.put("content", msg.content());
      }
      try {
        return MAPPER.writeValueAsString(root);
      } catch (IOException ex) {
        throw new ChatbotException("Failed building request JSON", ex);
      }
    }

    @Override
    public String streamChat(
        List<Conversation.ChatMessage> window, String model, Consumer<String> onDelta) {
      Objects.requireNonNull(window, "window");
      Objects.requireNonNull(model, "model");
      Objects.requireNonNull(onDelta, "onDelta");

      String endpoint = config.baseUrl() + "/chat/completions";
      String requestJson = buildRequestJson(window, model);
      Duration timeout = Duration.ofSeconds(config.requestTimeoutSeconds());
      int maxAttempts = config.maxRetries() + 1;

      for (int attempt = 1; attempt <= maxAttempts; attempt++) {
        logRedacted(
            "POST " + endpoint + " attempt=" + attempt + " model=" + model
                + " auth=Bearer " + config.apiKey());
        CompletableFuture<HttpTransport.StreamingResponse> future =
            transport.postJsonStream(endpoint, config.apiKey(), requestJson, timeout);
        inFlight.set(future);
        try (HttpTransport.StreamingResponse resp = future.get()) {
          inFlight.compareAndSet(future, null);
          int code = resp.statusCode();
          if (code >= 200 && code < 300) {
            SseParser parser = new SseParser();
            return parser.consumeLines(resp.lines(), onDelta);
          }
          String safeBody = SecretRedactor.redact(resp.bodyIfError(), config.apiKey());
          if ((code == 429 || code >= 500) && attempt < maxAttempts) {
            long delayMs = computeBackoffMs(resp.headers().get("retry-after"), attempt);
            logRedacted(
                "HTTP " + code + " retryable error (" + safeBody + "); waiting "
                    + delayMs + " ms before retry");
            sleepMsHook.accept(delayMs);
            continue;
          }
          throw new ChatbotException("HTTP " + code + " from LLM backend: " + safeBody);
        } catch (CancellationException ex) {
          inFlight.compareAndSet(future, null);
          throw new ChatbotException("Request cancelled", ex);
        } catch (InterruptedException ex) {
          inFlight.compareAndSet(future, null);
          Thread.currentThread().interrupt();
          throw new ChatbotException("Request interrupted", ex);
        } catch (ExecutionException ex) {
          inFlight.compareAndSet(future, null);
          String safeMsg =
              SecretRedactor.redact(
                  ex.getCause() == null ? ex.getMessage() : ex.getCause().getMessage(),
                  config.apiKey());
          if (attempt < maxAttempts) {
            long delayMs = computeBackoffMs(null, attempt);
            logRedacted("Transport failure (" + safeMsg + "); retrying in " + delayMs + " ms");
            sleepMsHook.accept(delayMs);
            continue;
          }
          throw new ChatbotException("LLM request failed after retries: " + safeMsg, ex.getCause());
        }
      }
      throw new ChatbotException("LLM request exhausted retries");
    }

    @Override
    public void cancelActive() {
      CompletableFuture<?> active = inFlight.getAndSet(null);
      if (active != null) {
        active.cancel(true);
      }
    }

    @Override
    public String modeName() {
      return "HTTP";
    }

    private void logRedacted(String raw) {
      logSink.accept(SecretRedactor.redact(raw, config.apiKey()));
    }

    private static long computeBackoffMs(String retryAfterHeader, int attempt) {
      if (retryAfterHeader != null && !retryAfterHeader.isBlank()) {
        try {
          long secs = Long.parseLong(retryAfterHeader.trim());
          if (secs > 0) {
            return secs * 1000L;
          }
        } catch (NumberFormatException ignored) {
          // Non-integer HTTP-date Retry-After falls back cleanly to exponential backoff.
        }
      }
      return 500L * (1L << Math.min(5, attempt - 1));
    }

    private static void defaultSleepMs(long ms) {
      try {
        Thread.sleep(ms);
      } catch (InterruptedException ex) {
        Thread.currentThread().interrupt();
        throw new ChatbotException("Retry wait interrupted", ex);
      }
    }
  }
}
