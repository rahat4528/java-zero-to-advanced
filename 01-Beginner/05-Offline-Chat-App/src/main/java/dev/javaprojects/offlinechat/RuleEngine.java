package dev.javaprojects.offlinechat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.random.RandomGenerator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Local pattern-matching engine reading {@code pattern => reply1 | reply2} rules with {@code *}
 * wildcards, {@code #} comments, and deterministic selection via an injected {@link
 * RandomGenerator}.
 */
public final class RuleEngine {
  private static final DateTimeFormatter TIME_FMT =
      DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT);
  private static final DateTimeFormatter DATE_FMT =
      DateTimeFormatter.ofPattern("EEEE, dd MMMM yyyy", Locale.ENGLISH);

  private static final List<String> FALLBACK_REPLIES =
      List.of(
          "I am not sure how to answer that offline. Try asking for the time, date, or /help.",
          "Could you rephrase that? Type /help to see available commands.",
          "Interesting! I do not have a matching rule for that yet.");

  private final List<CompiledRule> rules;
  private final RandomGenerator random;
  private final Clock clock;

  /** Creates a rule engine with explicit rules, random source, and clock. */
  public RuleEngine(List<Rule> rules, RandomGenerator random, Clock clock) {
    Objects.requireNonNull(rules, "rules must not be null");
    this.random = Objects.requireNonNull(random, "random must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    List<CompiledRule> compiled = new ArrayList<>(rules.size());
    for (Rule rule : rules) {
      compiled.add(new CompiledRule(rule, compileWildcardPattern(rule.pattern())));
    }
    this.rules = List.copyOf(compiled);
  }

  /** Parses rule text, returning the built engine along with 1-based malformed line warnings. */
  public static LoadResult parse(String content, RandomGenerator random, Clock clock) {
    Objects.requireNonNull(content, "content must not be null");
    String[] lines = content.split("\\R", -1);
    List<Rule> parsedRules = new ArrayList<>();
    List<String> warnings = new ArrayList<>();
    for (int i = 0; i < lines.length; i++) {
      int lineNum = i + 1;
      String trimmed = lines[i].trim();
      if (trimmed.isEmpty() || trimmed.startsWith("#")) {
        continue;
      }
      int arrowIdx = trimmed.indexOf("=>");
      if (arrowIdx < 0) {
        warnings.add("Line " + lineNum + ": missing '=>' separator");
        continue;
      }
      String patternPart = trimmed.substring(0, arrowIdx).trim();
      String replyPart = trimmed.substring(arrowIdx + 2).trim();
      if (patternPart.isEmpty()) {
        warnings.add("Line " + lineNum + ": empty pattern before '=>'");
        continue;
      }
      if (replyPart.isEmpty()) {
        warnings.add("Line " + lineNum + ": missing reply options after '=>'");
        continue;
      }
      String[] rawReplies = replyPart.split("\\|", -1);
      List<String> replies = new ArrayList<>();
      for (String raw : rawReplies) {
        String candidate = raw.trim();
        if (!candidate.isEmpty()) {
          replies.add(candidate);
        }
      }
      if (replies.isEmpty()) {
        warnings.add("Line " + lineNum + ": all reply options are blank");
        continue;
      }
      parsedRules.add(new Rule(patternPart, replies));
    }
    return new LoadResult(new RuleEngine(parsedRules, random, clock), List.copyOf(warnings));
  }

  /** Loads rules from a file path, falling back to the bundled {@code /rules.txt} resource. */
  public static LoadResult loadOrDefault(
      Path rulesFile, RandomGenerator random, Clock clock) throws IOException {
    if (rulesFile != null && Files.exists(rulesFile)) {
      String text = Files.readString(rulesFile, StandardCharsets.UTF_8);
      return parse(text, random, clock);
    }
    try (InputStream in = RuleEngine.class.getResourceAsStream("/rules.txt")) {
      if (in == null) {
        return new LoadResult(new RuleEngine(List.of(), random, clock), List.of());
      }
      String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
      return parse(text, random, clock);
    }
  }

  /** Generates a reply for {@code userInput}, applying case-insensitive wildcard capture. */
  public String replyTo(String userInput) {
    Objects.requireNonNull(userInput, "userInput must not be null");
    String cleaned = userInput.trim();
    for (CompiledRule entry : rules) {
      Matcher matcher = entry.regex().matcher(cleaned);
      if (matcher.matches()) {
        List<String> options = entry.rule().replies();
        String chosen = options.get(random.nextInt(options.size()));
        String populated = substituteWildcards(chosen, matcher);
        return substituteTimeTokens(populated);
      }
    }
    String lower = cleaned.toLowerCase(Locale.ROOT);
    if (lower.contains("time")) {
      return substituteTimeTokens("The current local time is {time}.");
    }
    if (lower.contains("date")) {
      return substituteTimeTokens("Today's date is {date}.");
    }
    return FALLBACK_REPLIES.get(random.nextInt(FALLBACK_REPLIES.size()));
  }

  /** Returns the number of loaded rules. */
  public int ruleCount() {
    return rules.size();
  }

  private String substituteTimeTokens(String template) {
    Instant now = clock.instant();
    String timeStr = TIME_FMT.format(now.atZone(clock.getZone()));
    String dateStr = DATE_FMT.format(now.atZone(clock.getZone()));
    return template.replace("{time}", timeStr).replace("{date}", dateStr);
  }

  private static String substituteWildcards(String template, Matcher matcher) {
    String result = template;
    if (matcher.groupCount() >= 1) {
      String first = Objects.requireNonNullElse(matcher.group(1), "").trim();
      result = result.replace("{*}", first);
    }
    for (int g = 1; g <= matcher.groupCount(); g++) {
      String captured = Objects.requireNonNullElse(matcher.group(g), "").trim();
      result = result.replace("{" + g + "}", captured);
    }
    return result;
  }

  private static Pattern compileWildcardPattern(String pattern) {
    StringBuilder regex = new StringBuilder("^");
    StringBuilder literal = new StringBuilder();
    for (int i = 0; i < pattern.length(); i++) {
      char ch = pattern.charAt(i);
      if (ch == '*') {
        if (!literal.isEmpty()) {
          regex.append(Pattern.quote(literal.toString()));
          literal.setLength(0);
        }
        regex.append("(.*?)");
      } else {
        literal.append(ch);
      }
    }
    if (!literal.isEmpty()) {
      regex.append(Pattern.quote(literal.toString()));
    }
    regex.append('$');
    return Pattern.compile(regex.toString(), Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
  }

  private record CompiledRule(Rule rule, Pattern regex) {}

  /** Loaded rule engine along with line-level parse warnings. */
  public record LoadResult(RuleEngine engine, List<String> warnings) {}
}
