package dev.javaprojects.aichatbot;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Heuristic context budget estimator ({@code ceil(chars / 4) + 4} overhead tokens per turn) and
 * conversation pruner guaranteeing preservation of system instructions and the latest user turn.
 */
public final class TokenBudget {
  private TokenBudget() {}

  /** Estimates token footprint for a single chat turn using documented 4-char heuristic. */
  public static int estimateMessageTokens(Conversation.ChatMessage message) {
    Objects.requireNonNull(message, "message");
    int contentLen = message.content() == null ? 0 : message.content().length();
    return Math.max(1, (contentLen + 3) / 4) + 4;
  }

  /** Sums estimated tokens across an entire ordered turn list. */
  public static int estimateTotalTokens(List<Conversation.ChatMessage> messages) {
    int sum = 0;
    for (Conversation.ChatMessage msg : messages) {
      sum += estimateMessageTokens(msg);
    }
    return sum;
  }

  /**
   * Trims oldest intermediate non-system turns until total estimated tokens fit within
   * {@code maxTokens} (or only pinned turns remain). Always preserves index 0 if role is
   * {@code system} AND always keeps the final turn.
   */
  public static List<Conversation.ChatMessage> trimToBudget(
      List<Conversation.ChatMessage> messages, int maxTokens) {
    Objects.requireNonNull(messages, "messages");
    if (messages.isEmpty()) {
      return List.of();
    }
    final List<Conversation.ChatMessage> working = new ArrayList<>(messages);
    boolean hasSystemHead = "system".equalsIgnoreCase(working.get(0).role());
    int minRemovableIndex = hasSystemHead ? 1 : 0;

    while (working.size() > (hasSystemHead ? 2 : 1)
        && estimateTotalTokens(working) > maxTokens) {
      if (minRemovableIndex < working.size() - 1) {
        working.remove(minRemovableIndex);
      } else {
        break;
      }
    }
    return List.copyOf(working);
  }
}
