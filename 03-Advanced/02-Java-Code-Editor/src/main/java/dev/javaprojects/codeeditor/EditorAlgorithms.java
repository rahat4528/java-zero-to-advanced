package dev.javaprojects.codeeditor;

import java.util.List;
import java.util.Objects;

/**
 * Pure editor text helpers: token-aware bracket matching (skipping comments/strings/text blocks),
 * auto-indent computation, and {@code Ctrl+/} comment toggling.
 */
public final class EditorAlgorithms {
  private EditorAlgorithms() {}

  /**
   * Finds matching partner bracket offset for bracket at {@code caretPos} (or immediately before
   * {@code caretPos}), ignoring brackets inside comments/strings/text blocks, or returns {@code -1}.
   */
  public static int findMatchingBracket(String text, int caretPos, LanguageDefinition lang) {
    Objects.requireNonNull(text, "text");
    Objects.requireNonNull(lang, "lang");
    if (text.isEmpty() || caretPos < 0 || caretPos > text.length()) {
      return -1;
    }
    boolean[] ignoredMask = buildIgnoredCharMask(text, lang);

    int targetIdx = -1;
    if (caretPos < text.length() && isBracket(text.charAt(caretPos)) && !ignoredMask[caretPos]) {
      targetIdx = caretPos;
    } else if (caretPos > 0
        && isBracket(text.charAt(caretPos - 1))
        && !ignoredMask[caretPos - 1]) {
      targetIdx = caretPos - 1;
    }
    if (targetIdx < 0) {
      return -1;
    }

    char openOrClose = text.charAt(targetIdx);
    boolean forward = isOpenBracket(openOrClose);
    char expectedPartner = matchingChar(openOrClose);
    int step = forward ? 1 : -1;
    int depth = 0;

    for (int index = targetIdx; index >= 0 && index < text.length(); index += step) {
      if (ignoredMask[index]) {
        continue;
      }
      char ch = text.charAt(index);
      if (ch == openOrClose) {
        depth++;
      } else if (ch == expectedPartner) {
        depth--;
        if (depth == 0) {
          return index;
        }
      }
    }
    return -1;
  }

  /** Computes indentation inserted after pressing Enter at {@code caretPos}. */
  public static String computeAutoIndent(String text, int caretPos) {
    Objects.requireNonNull(text, "text");
    int safeCaret = Math.max(0, Math.min(caretPos, text.length()));
    int lineStart = text.lastIndexOf('\n', Math.max(0, safeCaret - 1));
    lineStart = lineStart < 0 ? 0 : lineStart + 1;
    final StringBuilder indent = new StringBuilder();
    for (int index = lineStart; index < safeCaret; index++) {
      char ch = text.charAt(index);
      if (ch == ' ' || ch == '\t') {
        indent.append(ch);
      } else {
        break;
      }
    }
    String beforeCaret = text.substring(lineStart, safeCaret).stripTrailing();
    if (beforeCaret.endsWith("{") || beforeCaret.endsWith(":")) {
      indent.append("  ");
    }
    return indent.toString();
  }

  /** Toggles line comment prefixes across every line intersecting {@code [selStart, selEnd]}. */
  public static String toggleLineComments(
      String text, int selStart, int selEnd, LanguageDefinition lang) {
    Objects.requireNonNull(text, "text");
    Objects.requireNonNull(lang, "lang");
    String marker = lang.lineComment();
    if (marker.isEmpty()) {
      return text;
    }
    String[] lines = text.split("\n", -1);
    int startLine = lineNumberAtOffset(text, Math.min(selStart, selEnd));
    int endLine = lineNumberAtOffset(text, Math.max(selStart, selEnd));

    boolean allCommented = true;
    for (int idx = startLine; idx <= endLine; idx++) {
      String trimmed = lines[idx].stripLeading();
      if (!trimmed.isEmpty() && !trimmed.startsWith(marker)) {
        allCommented = false;
        break;
      }
    }

    for (int idx = startLine; idx <= endLine; idx++) {
      String line = lines[idx];
      if (allCommented) {
        int mIdx = line.indexOf(marker);
        if (mIdx >= 0) {
          int removeEnd = mIdx + marker.length();
          if (removeEnd < line.length() && line.charAt(removeEnd) == ' ') {
            removeEnd++;
          }
          lines[idx] = line.substring(0, mIdx) + line.substring(removeEnd);
        }
      } else if (!line.isBlank()) {
        lines[idx] = marker + " " + line;
      }
    }
    return String.join("\n", lines);
  }

  private static boolean[] buildIgnoredCharMask(String text, LanguageDefinition lang) {
    boolean[] ignored = new boolean[text.length()];
    String[] lines = text.split("\n", -1);
    List<Tokenizer.LineResult> tokens = Tokenizer.tokenizeAll(text, lang);
    int lineStart = 0;
    for (int row = 0; row < lines.length; row++) {
      for (Tokenizer.TokenSpan span : tokens.get(row).spans()) {
        Tokenizer.TokenKind kind = span.kind();
        if (kind == Tokenizer.TokenKind.COMMENT
            || kind == Tokenizer.TokenKind.STRING
            || kind == Tokenizer.TokenKind.TEXT_BLOCK
            || kind == Tokenizer.TokenKind.CHAR) {
          int start = lineStart + span.startOffset();
          int end = Math.min(text.length(), start + span.length());
          for (int k = start; k < end; k++) {
            ignored[k] = true;
          }
        }
      }
      lineStart += lines[row].length() + 1;
    }
    return ignored;
  }

  private static int lineNumberAtOffset(String text, int offset) {
    int safe = Math.max(0, Math.min(offset, text.length()));
    int line = 0;
    for (int index = 0; index < safe; index++) {
      if (text.charAt(index) == '\n') {
        line++;
      }
    }
    return line;
  }

  private static boolean isBracket(char ch) {
    return ch == '(' || ch == ')' || ch == '[' || ch == ']' || ch == '{' || ch == '}';
  }

  private static boolean isOpenBracket(char ch) {
    return ch == '(' || ch == '[' || ch == '{';
  }

  private static char matchingChar(char ch) {
    return switch (ch) {
      case '(' -> ')';
      case ')' -> '(';
      case '[' -> ']';
      case ']' -> '[';
      case '{' -> '}';
      case '}' -> '{';
      default -> '\0';
    };
  }
}
