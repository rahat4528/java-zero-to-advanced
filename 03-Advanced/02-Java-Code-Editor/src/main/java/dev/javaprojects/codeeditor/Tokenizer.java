package dev.javaprojects.codeeditor;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;

/**
 * Pure line-state tokenizer supporting incremental per-line re-highlighting, multiline block
 * comments, multiline text blocks ({@code """}), string literals masking comment delimiters, and
 * JSON-driven keywords/types/numbers.
 */
public final class Tokenizer {
  /** Multiline lexer state carried into and out of each line. */
  public enum LineState {
    NORMAL,
    IN_BLOCK_COMMENT,
    IN_TEXT_BLOCK
  }

  /** Lexical token classification styled by UI themes. */
  public enum TokenKind {
    KEYWORD,
    TYPE,
    COMMENT,
    STRING,
    TEXT_BLOCK,
    CHAR,
    NUMBER,
    PLAIN
  }

  /** Half-open token span relative to the start of a single line. */
  public record TokenSpan(int startOffset, int length, TokenKind kind) {}

  /** Tokenization result for one line plus state carried to the next line. */
  public record LineResult(List<TokenSpan> spans, LineState endState) {
    /** Creates an unmodifiable defensive copy of token spans. */
    public LineResult {
      spans = spans == null ? List.of() : List.copyOf(spans);
    }
  }

  private Tokenizer() {}

  /** Tokenizes an entire multi-line buffer from top to bottom cleanly. */
  public static List<LineResult> tokenizeAll(String text, LanguageDefinition lang) {
    Objects.requireNonNull(text, "text");
    Objects.requireNonNull(lang, "lang");
    String[] lines = text.split("\n", -1);
    final List<LineResult> results = new ArrayList<>(lines.length);
    LineState state = LineState.NORMAL;
    for (String line : lines) {
      LineResult res = tokenizeLine(line, state, lang);
      results.add(res);
      state = res.endState();
    }
    return results;
  }

  /**
   * Re-tokenizes starting at {@code startLine} and stops early once {@code endState} converges with
   * cached state cleanly.
   *
   * @return number of lines actually re-lexed
   */
  public static int rehighlightFromLine(
      List<String> lines, int startLine, List<LineResult> cache, LanguageDefinition lang) {
    Objects.requireNonNull(lines, "lines");
    Objects.requireNonNull(cache, "cache");
    Objects.requireNonNull(lang, "lang");
    while (cache.size() > lines.size()) {
      cache.remove(cache.size() - 1);
    }
    int from = Math.max(0, Math.min(startLine, lines.size() - 1));
    LineState state = from == 0 ? LineState.NORMAL : cache.get(from - 1).endState();
    int updatedCount = 0;

    for (int lineIdx = from; lineIdx < lines.size(); lineIdx++) {
      LineResult next = tokenizeLine(lines.get(lineIdx), state, lang);
      boolean hadPrior = lineIdx < cache.size();
      LineState prevEnd = hadPrior ? cache.get(lineIdx).endState() : null;
      if (hadPrior) {
        cache.set(lineIdx, next);
      } else {
        cache.add(next);
      }
      updatedCount++;
      state = next.endState();
      if (hadPrior && state == prevEnd && lineIdx > from) {
        break;
      }
    }
    return updatedCount;
  }

  /** Tokenizes one line given {@code startState}, tracking escapes inside strings & text blocks. */
  public static LineResult tokenizeLine(
      String line, LineState startState, LanguageDefinition lang) {
    Objects.requireNonNull(line, "line");
    Objects.requireNonNull(startState, "startState");
    Objects.requireNonNull(lang, "lang");

    int len = line.length();
    if (len == 0) {
      return new LineResult(List.of(), startState);
    }
    final List<TokenSpan> spans = new ArrayList<>();
    LineState state = startState;
    int pos = 0;

    while (pos < len) {
      if (state == LineState.IN_BLOCK_COMMENT) {
        String endMarker = lang.blockCommentEnd();
        int closeIdx = endMarker.isEmpty() ? -1 : line.indexOf(endMarker, pos);
        if (closeIdx < 0) {
          spans.add(new TokenSpan(pos, len - pos, TokenKind.COMMENT));
          return new LineResult(spans, LineState.IN_BLOCK_COMMENT);
        }
        int afterClose = closeIdx + endMarker.length();
        spans.add(new TokenSpan(pos, afterClose - pos, TokenKind.COMMENT));
        pos = afterClose;
        state = LineState.NORMAL;
        continue;
      }

      if (state == LineState.IN_TEXT_BLOCK) {
        String delim = lang.textBlockDelimiter();
        int closeIdx = findClosingTextBlock(line, pos, delim);
        if (closeIdx < 0) {
          spans.add(new TokenSpan(pos, len - pos, TokenKind.TEXT_BLOCK));
          return new LineResult(spans, LineState.IN_TEXT_BLOCK);
        }
        int afterClose = closeIdx + delim.length();
        spans.add(new TokenSpan(pos, afterClose - pos, TokenKind.TEXT_BLOCK));
        pos = afterClose;
        state = LineState.NORMAL;
        continue;
      }

      // NORMAL state
      if (!lang.lineComment().isEmpty() && line.startsWith(lang.lineComment(), pos)) {
        spans.add(new TokenSpan(pos, len - pos, TokenKind.COMMENT));
        return new LineResult(spans, LineState.NORMAL);
      }

      if (!lang.blockCommentStart().isEmpty() && line.startsWith(lang.blockCommentStart(), pos)) {
        String startMarker = lang.blockCommentStart();
        String endMarker = lang.blockCommentEnd();
        int closeIdx = line.indexOf(endMarker, pos + startMarker.length());
        if (closeIdx < 0) {
          spans.add(new TokenSpan(pos, len - pos, TokenKind.COMMENT));
          return new LineResult(spans, LineState.IN_BLOCK_COMMENT);
        }
        int afterClose = closeIdx + endMarker.length();
        spans.add(new TokenSpan(pos, afterClose - pos, TokenKind.COMMENT));
        pos = afterClose;
        continue;
      }

      if (!lang.textBlockDelimiter().isEmpty() && line.startsWith(lang.textBlockDelimiter(), pos)) {
        String delim = lang.textBlockDelimiter();
        int closeIdx = findClosingTextBlock(line, pos + delim.length(), delim);
        if (closeIdx < 0) {
          spans.add(new TokenSpan(pos, len - pos, TokenKind.TEXT_BLOCK));
          return new LineResult(spans, LineState.IN_TEXT_BLOCK);
        }
        int afterClose = closeIdx + delim.length();
        spans.add(new TokenSpan(pos, afterClose - pos, TokenKind.TEXT_BLOCK));
        pos = afterClose;
        continue;
      }

      if (line.startsWith(lang.stringDelimiter(), pos)) {
        int end = consumeQuotedLiteral(line, pos, lang.stringDelimiter().charAt(0));
        spans.add(new TokenSpan(pos, end - pos, TokenKind.STRING));
        pos = end;
        continue;
      }

      if (!lang.charDelimiter().isEmpty() && line.startsWith(lang.charDelimiter(), pos)) {
        int end = consumeQuotedLiteral(line, pos, lang.charDelimiter().charAt(0));
        spans.add(new TokenSpan(pos, end - pos, TokenKind.CHAR));
        pos = end;
        continue;
      }

      char ch = line.charAt(pos);
      if (isIdentStart(ch)) {
        int end = pos + 1;
        while (end < len && isIdentPart(line.charAt(end))) {
          end++;
        }
        String word = line.substring(pos, end);
        TokenKind kind =
            lang.keywords().contains(word)
                ? TokenKind.KEYWORD
                : (lang.types().contains(word) ? TokenKind.TYPE : TokenKind.PLAIN);
        if (kind != TokenKind.PLAIN) {
          spans.add(new TokenSpan(pos, end - pos, kind));
        }
        pos = end;
        continue;
      }

      if (Character.isDigit(ch)) {
        Matcher numMatcher = lang.numberPattern().matcher(line);
        numMatcher.region(pos, len);
        if (numMatcher.lookingAt()) {
          int end = numMatcher.end();
          spans.add(new TokenSpan(pos, end - pos, TokenKind.NUMBER));
          pos = end;
          continue;
        }
      }
      pos++;
    }
    return new LineResult(spans, state);
  }

  private static int findClosingTextBlock(String line, int fromPos, String delim) {
    if (delim.isEmpty()) {
      return -1;
    }
    int pos = fromPos;
    while (pos <= line.length() - delim.length()) {
      if (line.charAt(pos) == '\\') {
        pos += 2;
        continue;
      }
      if (line.startsWith(delim, pos)) {
        return pos;
      }
      pos++;
    }
    return -1;
  }

  private static int consumeQuotedLiteral(String line, int startPos, char quoteChar) {
    int pos = startPos + 1;
    while (pos < line.length()) {
      char ch = line.charAt(pos);
      if (ch == '\\') {
        pos += 2;
        continue;
      }
      if (ch == quoteChar) {
        return pos + 1;
      }
      pos++;
    }
    return line.length();
  }

  private static boolean isIdentStart(char ch) {
    return Character.isLetter(ch) || ch == '_' || ch == '$';
  }

  private static boolean isIdentPart(char ch) {
    return Character.isLetterOrDigit(ch) || ch == '_' || ch == '$';
  }
}
