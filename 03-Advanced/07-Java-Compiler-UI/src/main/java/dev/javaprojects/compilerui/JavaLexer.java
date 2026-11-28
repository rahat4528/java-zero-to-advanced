package dev.javaprojects.compilerui;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Hand-written Java 21 lexical analyzer preserving source positions, text blocks, and escapes. */
public final class JavaLexer {
  private static final Set<String> KEYWORDS =
      Set.of(
          "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char", "class",
          "const", "continue", "default", "do", "double", "else", "enum", "extends", "final",
          "finally", "float", "for", "goto", "if", "implements", "import", "instanceof", "int",
          "interface", "long", "native", "new", "package", "private", "protected", "public",
          "record", "return", "sealed", "permits", "non-sealed", "short", "static", "strictfp",
          "super", "switch", "synchronized", "this", "throw", "throws", "transient", "try",
          "var", "void", "volatile", "while", "yield", "true", "false", "null");

  /** Token category assigned by {@link JavaLexer}. */
  public enum TokenType {
    KEYWORD,
    IDENTIFIER,
    NUMBER,
    STRING,
    TEXT_BLOCK,
    CHAR,
    COMMENT_LINE,
    COMMENT_BLOCK,
    OPERATOR,
    PUNCTUATION,
    UNKNOWN
  }

  /** Immutable lexical token carrying decoded lexeme and 1-based source location. */
  public record Token(
      TokenType type,
      String lexeme,
      int line,
      int column,
      int startOffset,
      int endOffset) {}

  private JavaLexer() {}

  /** Tokenizes Java source text cleanly after translating JLS {@code \\uXXXX} unicode escapes. */
  public static List<Token> tokenize(String source) {
    Objects.requireNonNull(source, "source");
    String text = decodeUnicodeEscapes(source);
    List<Token> tokens = new ArrayList<>();
    int pos = 0;
    int line = 1;
    int col = 1;
    int len = text.length();

    while (pos < len) {
      char ch = text.charAt(pos);
      if (ch == '\r' || ch == '\n') {
        if (ch == '\r' && pos + 1 < len && text.charAt(pos + 1) == '\n') {
          pos += 2;
        } else {
          pos++;
        }
        line++;
        col = 1;
        continue;
      }
      if (Character.isWhitespace(ch)) {
        pos++;
        col++;
        continue;
      }

      if (ch == '/' && pos + 1 < len && text.charAt(pos + 1) == '/') {
        int start = pos;
        int startCol = col;
        pos += 2;
        col += 2;
        while (pos < len && text.charAt(pos) != '\n' && text.charAt(pos) != '\r') {
          pos++;
          col++;
        }
        tokens.add(
            new Token(
                TokenType.COMMENT_LINE, text.substring(start, pos), line, startCol, start, pos));
        continue;
      }

      if (ch == '/' && pos + 1 < len && text.charAt(pos + 1) == '*') {
        int start = pos;
        int startLine = line;
        int startCol = col;
        pos += 2;
        col += 2;
        while (pos < len) {
          char cur = text.charAt(pos);
          if (cur == '*' && pos + 1 < len && text.charAt(pos + 1) == '/') {
            pos += 2;
            col += 2;
            break;
          }
          if (cur == '\r' || cur == '\n') {
            if (cur == '\r' && pos + 1 < len && text.charAt(pos + 1) == '\n') {
              pos += 2;
            } else {
              pos++;
            }
            line++;
            col = 1;
          } else {
            pos++;
            col++;
          }
        }
        tokens.add(
            new Token(
                TokenType.COMMENT_BLOCK,
                text.substring(start, pos),
                startLine,
                startCol,
                start,
                pos));
        continue;
      }

      if (text.startsWith("\"\"\"", pos)) {
        int start = pos;
        int startLine = line;
        int startCol = col;
        pos += 3;
        col += 3;
        while (pos < len) {
          char cur = text.charAt(pos);
          if (cur == '\\' && pos + 1 < len) {
            char next = text.charAt(pos + 1);
            if (next == '\r' || next == '\n') {
              pos += (next == '\r' && pos + 2 < len && text.charAt(pos + 2) == '\n') ? 3 : 2;
              line++;
              col = 1;
            } else {
              pos += 2;
              col += 2;
            }
            continue;
          }
          if (text.startsWith("\"\"\"", pos)) {
            pos += 3;
            col += 3;
            break;
          }
          if (cur == '\r' || cur == '\n') {
            if (cur == '\r' && pos + 1 < len && text.charAt(pos + 1) == '\n') {
              pos += 2;
            } else {
              pos++;
            }
            line++;
            col = 1;
          } else {
            pos++;
            col++;
          }
        }
        tokens.add(
            new Token(
                TokenType.TEXT_BLOCK, text.substring(start, pos), startLine, startCol, start, pos));
        continue;
      }

      if (ch == '"' || ch == '\'') {
        int start = pos;
        int startCol = col;
        char quote = ch;
        pos++;
        col++;
        while (pos < len) {
          char cur = text.charAt(pos);
          if (cur == '\\' && pos + 1 < len) {
            pos += 2;
            col += 2;
            continue;
          }
          if (cur == quote) {
            pos++;
            col++;
            break;
          }
          if (cur == '\r' || cur == '\n') {
            break;
          }
          pos++;
          col++;
        }
        TokenType type = quote == '"' ? TokenType.STRING : TokenType.CHAR;
        tokens.add(new Token(type, text.substring(start, pos), line, startCol, start, pos));
        continue;
      }

      if (Character.isDigit(ch)) {
        int start = pos;
        int startCol = col;
        while (pos < len) {
          char cur = text.charAt(pos);
          if (Character.isLetterOrDigit(cur)
              || cur == '_'
              || cur == '.'
              || ((cur == '+' || cur == '-')
                  && pos > start
                  && (text.charAt(pos - 1) == 'e'
                      || text.charAt(pos - 1) == 'E'
                      || text.charAt(pos - 1) == 'p'
                      || text.charAt(pos - 1) == 'P'))) {
            pos++;
            col++;
          } else {
            break;
          }
        }
        tokens.add(
            new Token(TokenType.NUMBER, text.substring(start, pos), line, startCol, start, pos));
        continue;
      }

      if (Character.isJavaIdentifierStart(ch)) {
        int start = pos;
        int startCol = col;
        while (pos < len && Character.isJavaIdentifierPart(text.charAt(pos))) {
          pos++;
          col++;
        }
        String word = text.substring(start, pos);
        TokenType type = KEYWORDS.contains(word) ? TokenType.KEYWORD : TokenType.IDENTIFIER;
        tokens.add(new Token(type, word, line, startCol, start, pos));
        continue;
      }

      if ("(){}[];,.@".indexOf(ch) >= 0) {
        tokens.add(new Token(TokenType.PUNCTUATION, String.valueOf(ch), line, col, pos, pos + 1));
        pos++;
        col++;
        continue;
      }

      if ("+-*/%&|^~!<>?:=".indexOf(ch) >= 0) {
        int start = pos;
        int startCol = col;
        while (pos < len && "+-*/%&|^~!<>?:=".indexOf(text.charAt(pos)) >= 0 && pos - start < 3) {
          String candidate = text.substring(start, pos + 1);
          if ("//".equals(candidate) || "/*".equals(candidate)) {
            break;
          }
          pos++;
          col++;
        }
        tokens.add(
            new Token(TokenType.OPERATOR, text.substring(start, pos), line, startCol, start, pos));
        continue;
      }

      tokens.add(new Token(TokenType.UNKNOWN, String.valueOf(ch), line, col, pos, pos + 1));
      pos++;
      col++;
    }
    return List.copyOf(tokens);
  }

  /** Decodes Java JLS unicode escapes ({@code \\uXXXX}) cleanly outside double-backslash pairs. */
  static String decodeUnicodeEscapes(String input) {
    StringBuilder sb = new StringBuilder(input.length());
    int i = 0;
    int len = input.length();
    while (i < len) {
      char ch = input.charAt(i);
      if (ch == '\\') {
        int backslashRun = 0;
        while (i + backslashRun < len && input.charAt(i + backslashRun) == '\\') {
          backslashRun++;
        }
        if (backslashRun % 2 == 1 && i + backslashRun < len && input.charAt(i + backslashRun) == 'u') {
          for (int k = 0; k < backslashRun - 1; k++) {
            sb.append('\\');
          }
          int uStart = i + backslashRun;
          while (uStart < len && input.charAt(uStart) == 'u') {
            uStart++;
          }
          if (uStart + 4 <= len) {
            String hex = input.substring(uStart, uStart + 4);
            try {
              int codeUnit = Integer.parseInt(hex, 16);
              sb.append((char) codeUnit);
              i = uStart + 4;
              continue;
            } catch (NumberFormatException ignored) {
              // Preserve malformed escape sequence verbatim so lexer stays resilient.
            }
          }
        }
        for (int k = 0; k < backslashRun; k++) {
          sb.append('\\');
        }
        i += backslashRun;
        continue;
      }
      sb.append(ch);
      i++;
    }
    return sb.toString();
  }
}
