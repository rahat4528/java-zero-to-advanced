package dev.javaprojects.madlibs;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Parsed Mad Libs story template supporting {@code {type}}, indexed reuse {@code {type#1}}, and
 * escaped literal braces {@code {{} / {@code }}}.
 */
public final class Template {
  private final String name;
  private final List<Token> tokens;

  /** Creates a template with a display name and parsed token list. */
  public Template(String name, List<Token> tokens) {
    this.name = Objects.requireNonNull(name, "name must not be null");
    this.tokens = List.copyOf(Objects.requireNonNull(tokens, "tokens must not be null"));
  }

  /** Parses template source text into tokens, reporting 1-based line numbers on syntax errors. */
  public static Template parse(String name, String source) {
    Objects.requireNonNull(name, "name must not be null");
    Objects.requireNonNull(source, "source must not be null");

    List<Token> parsed = new ArrayList<>();
    StringBuilder literal = new StringBuilder();
    int line = 1;
    int occurrenceCounter = 0;
    int i = 0;
    int len = source.length();

    while (i < len) {
      char ch = source.charAt(i);
      if (ch == '\n') {
        line++;
        literal.append(ch);
        i++;
        continue;
      }
      if (ch == '{') {
        if (i + 1 < len && source.charAt(i + 1) == '{') {
          literal.append('{');
          i += 2;
          continue;
        }
        if (!literal.isEmpty()) {
          parsed.add(new Token.TextToken(literal.toString()));
          literal.setLength(0);
        }
        int startLine = line;
        int close = findClosingBrace(source, i + 1, startLine);
        String inner = source.substring(i + 1, close).trim();
        if (inner.isEmpty()) {
          throw new TemplateParseException("Line " + startLine + ": empty placeholder '{}'");
        }
        parsed.add(createPlaceholderToken(inner, occurrenceCounter++));
        i = close + 1;
        continue;
      }
      if (ch == '}') {
        if (i + 1 < len && source.charAt(i + 1) == '}') {
          literal.append('}');
          i += 2;
          continue;
        }
        throw new TemplateParseException("Line " + line + ": unmatched '}'");
      }
      literal.append(ch);
      i++;
    }

    if (!literal.isEmpty()) {
      parsed.add(new Token.TextToken(literal.toString()));
    }
    return new Template(name, parsed);
  }

  /** Returns template identifier/filename. */
  public String name() {
    return name;
  }

  /** Returns immutable token stream. */
  public List<Token> tokens() {
    return tokens;
  }

  private static int findClosingBrace(String source, int startIdx, int startLine) {
    for (int j = startIdx; j < source.length(); j++) {
      char c = source.charAt(j);
      if (c == '}') {
        return j;
      }
      if (c == '{' || c == '\n' || c == '\r') {
        throw new TemplateParseException(
            "Line " + startLine + ": unmatched '{' before closing '}'");
      }
    }
    throw new TemplateParseException("Line " + startLine + ": unmatched '{' at end of template");
  }

  private static Token.PlaceholderToken createPlaceholderToken(String inner, int occIdx) {
    int hashIdx = inner.indexOf('#');
    if (hashIdx >= 0) {
      String type = inner.substring(0, hashIdx).trim().toLowerCase(Locale.ROOT);
      String tag = inner.substring(hashIdx + 1).trim();
      if (type.isEmpty() || tag.isEmpty()) {
        throw new TemplateParseException("Malformed indexed placeholder '{" + inner + "}'");
      }
      String key = type + "#" + tag;
      return new Token.PlaceholderToken(key, inner, type, true);
    }
    String type = inner.toLowerCase(Locale.ROOT);
    return new Token.PlaceholderToken(type + "@" + occIdx, inner, type, false);
  }
}
