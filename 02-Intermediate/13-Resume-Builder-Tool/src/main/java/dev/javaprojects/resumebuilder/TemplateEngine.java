package dev.javaprojects.resumebuilder;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Lightweight template engine supporting {@code {{var}}}, {@code {{#if key}}...{{/if}}}, and
 * nested {@code {{#each list}}...{{/each}}} blocks with optional HTML escaping.
 */
public final class TemplateEngine {
  private TemplateEngine() {}

  /** Renders {@code template} using hierarchical context {@code rootContext}. */
  public static String render(
      String template, Map<String, Object> rootContext, boolean htmlEscape) {
    Objects.requireNonNull(template, "template must not be null");
    Objects.requireNonNull(rootContext, "rootContext must not be null");
    Deque<Map<String, Object>> stack = new ArrayDeque<>();
    stack.push(rootContext);
    StringBuilder out = new StringBuilder();
    renderBlock(template, 0, template.length(), stack, htmlEscape, out);
    return out.toString();
  }

  /** Escapes HTML meta-characters cleanly so untrusted text cannot inject tags or scripts. */
  public static String escapeHtml(String raw) {
    if (raw == null || raw.isEmpty()) {
      return "";
    }
    StringBuilder sb = new StringBuilder(raw.length());
    for (int i = 0; i < raw.length(); i++) {
      char c = raw.charAt(i);
      switch (c) {
        case '&' -> sb.append("&amp;");
        case '<' -> sb.append("&lt;");
        case '>' -> sb.append("&gt;");
        case '"' -> sb.append("&quot;");
        case '\'' -> sb.append("&#39;");
        default -> sb.append(c);
      }
    }
    return sb.toString();
  }

  private static void renderBlock(
      String src,
      int from,
      int to,
      Deque<Map<String, Object>> stack,
      boolean htmlEscape,
      StringBuilder out) {
    int pos = from;
    while (pos < to) {
      int open = src.indexOf("{{", pos);
      if (open < 0 || open >= to) {
        out.append(src, pos, to);
        return;
      }
      out.append(src, pos, open);
      int close = src.indexOf("}}", open + 2);
      if (close < 0 || close >= to) {
        throw new ResumeException("Unclosed template tag '{{' at offset " + open);
      }
      String tag = src.substring(open + 2, close).trim();
      if (tag.startsWith("#each ")) {
        String key = tag.substring(6).trim();
        int endTagStart = findMatchingEnd(src, close + 2, to, "#each ", "/each");
        Object resolved = lookup(stack, key);
        if (resolved instanceof List<?> list) {
          for (Object item : list) {
            Map<String, Object> frame = toScopeMap(item);
            stack.push(frame);
            renderBlock(src, close + 2, endTagStart, stack, htmlEscape, out);
            stack.pop();
          }
        }
        pos = endTagStart + "{{/each}}".length();
      } else if (tag.startsWith("#if ")) {
        String key = tag.substring(4).trim();
        int endTagStart = findMatchingEnd(src, close + 2, to, "#if ", "/if");
        if (isTruthy(lookup(stack, key))) {
          renderBlock(src, close + 2, endTagStart, stack, htmlEscape, out);
        }
        pos = endTagStart + "{{/if}}".length();
      } else {
        Object val = lookup(stack, tag);
        String str = val == null ? "" : val.toString();
        out.append(htmlEscape ? escapeHtml(str) : str);
        pos = close + 2;
      }
    }
  }

  private static int findMatchingEnd(
      String src, int start, int limit, String openPrefix, String closeName) {
    int depth = 1;
    int pos = start;
    String fullClose = "{{/" + closeName.substring(1) + "}}";
    while (pos < limit) {
      int nextOpen = src.indexOf("{{", pos);
      if (nextOpen < 0 || nextOpen >= limit) {
        break;
      }
      int nextClose = src.indexOf("}}", nextOpen + 2);
      if (nextClose < 0 || nextClose >= limit) {
        break;
      }
      String tag = src.substring(nextOpen + 2, nextClose).trim();
      if (tag.startsWith(openPrefix)) {
        depth++;
      } else if (closeName.equals(tag)) {
        depth--;
        if (depth == 0) {
          return nextOpen;
        }
      }
      pos = nextClose + 2;
    }
    throw new ResumeException("Missing closing tag " + fullClose);
  }

  private static Object lookup(Deque<Map<String, Object>> stack, String key) {
    for (Map<String, Object> frame : stack) {
      if (frame.containsKey(key)) {
        return frame.get(key);
      }
    }
    return null;
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> toScopeMap(Object item) {
    if (item instanceof Map<?, ?> map) {
      return (Map<String, Object>) map;
    }
    Map<String, Object> single = new LinkedHashMap<>();
    single.put(".", item == null ? "" : item.toString());
    return single;
  }

  private static boolean isTruthy(Object val) {
    if (val == null) {
      return false;
    }
    if (val instanceof Boolean b) {
      return b;
    }
    if (val instanceof String s) {
      return !s.isBlank();
    }
    if (val instanceof List<?> l) {
      return !l.isEmpty();
    }
    return true;
  }
}
