package dev.javaprojects.voicecommand;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Normalizes spoken or typed phrases (lowercasing, filler removal, English number words to digits)
 * and extracts typed intents and arguments.
 */
public final class CommandParser {
  /** Supported assistant intents recognized by the parser. */
  public enum Intent {
    TIME,
    DATE,
    ADD_NOTE,
    LIST_NOTES,
    OPEN_NOTES,
    SET_TIMER,
    HELP,
    STOP_LISTENING,
    UNKNOWN
  }

  /** Parsed command containing recognized intent, normalized phrase, and optional slot values. */
  public record ParsedCommand(
      Intent intent, String normalizedPhrase, String textArgument, Integer minutes) {}

  private static final List<String> POLITE_PREFIXES =
      List.of(
          "please ",
          "could you ",
          "would you ",
          "can you ",
          "kindly ",
          "hey assistant ",
          "ok assistant ",
          "okay assistant ",
          "assistant ");

  private static final Pattern MULTI_SPACE = Pattern.compile("\\s+");
  private static final Pattern TRAILING_PUNCT = Pattern.compile("[?.!,;:]+$");
  private static final Pattern TIMER_PATTERN =
      Pattern.compile("^(?:set (?:a )?timer(?: for)?|timer(?: for)?)\\s+(.+?)\\s+minutes?$");

  private static final Map<String, Integer> ONES =
      Map.ofEntries(
          Map.entry("zero", 0),
          Map.entry("one", 1),
          Map.entry("a", 1),
          Map.entry("an", 1),
          Map.entry("two", 2),
          Map.entry("three", 3),
          Map.entry("four", 4),
          Map.entry("five", 5),
          Map.entry("six", 6),
          Map.entry("seven", 7),
          Map.entry("eight", 8),
          Map.entry("nine", 9),
          Map.entry("ten", 10),
          Map.entry("eleven", 11),
          Map.entry("twelve", 12),
          Map.entry("thirteen", 13),
          Map.entry("fourteen", 14),
          Map.entry("fifteen", 15),
          Map.entry("sixteen", 16),
          Map.entry("seventeen", 17),
          Map.entry("eighteen", 18),
          Map.entry("nineteen", 19));

  private static final Map<String, Integer> TENS =
      Map.of(
          "twenty", 20,
          "thirty", 30,
          "forty", 40,
          "fifty", 50,
          "sixty", 60,
          "seventy", 70,
          "eighty", 80,
          "ninety", 90);

  /** Parses raw recognized speech or typed user text into a structured {@link ParsedCommand}. */
  public ParsedCommand parse(String rawInput) {
    if (rawInput == null || rawInput.isBlank()) {
      return new ParsedCommand(Intent.UNKNOWN, "", null, null);
    }
    String rawTrimmed = MULTI_SPACE.matcher(rawInput.trim()).replaceAll(" ");
    String strippedOriginal = stripPoliteWrappersPreservingCase(rawTrimmed);
    String norm = TRAILING_PUNCT.matcher(strippedOriginal.toLowerCase(Locale.ROOT)).replaceAll("")
        .trim();
    norm = MULTI_SPACE.matcher(norm).replaceAll(" ");
    if (norm.isEmpty()) {
      return new ParsedCommand(Intent.UNKNOWN, "", null, null);
    }

    if (matchesTime(norm)) {
      return new ParsedCommand(Intent.TIME, norm, null, null);
    }
    if (matchesDate(norm)) {
      return new ParsedCommand(Intent.DATE, norm, null, null);
    }
    if (norm.equals("list notes")
        || norm.equals("show notes")
        || norm.equals("show my notes")
        || norm.equals("list my notes")
        || norm.equals("read notes")) {
      return new ParsedCommand(Intent.LIST_NOTES, norm, null, null);
    }
    if (norm.equals("open notes") || norm.equals("open my notes")) {
      return new ParsedCommand(Intent.OPEN_NOTES, norm, null, null);
    }
    if (norm.equals("help")
        || norm.equals("what can you do")
        || norm.equals("list commands")
        || norm.equals("commands")) {
      return new ParsedCommand(Intent.HELP, norm, null, null);
    }
    if (norm.equals("stop listening")
        || norm.equals("stop")
        || norm.equals("quit")
        || norm.equals("exit")
        || norm.equals("goodbye")) {
      return new ParsedCommand(Intent.STOP_LISTENING, norm, null, null);
    }
    if (norm.startsWith("add note ") || norm.equals("add note")) {
      String noteBody = extractNoteBody(strippedOriginal, "add note");
      if (noteBody.isEmpty()) {
        return new ParsedCommand(Intent.UNKNOWN, norm, null, null);
      }
      return new ParsedCommand(Intent.ADD_NOTE, norm, noteBody, null);
    }
    if (norm.startsWith("take note ") || norm.startsWith("remember ")) {
      String prefix = norm.startsWith("take note ") ? "take note" : "remember";
      String noteBody = extractNoteBody(strippedOriginal, prefix);
      if (noteBody.isEmpty()) {
        return new ParsedCommand(Intent.UNKNOWN, norm, null, null);
      }
      return new ParsedCommand(Intent.ADD_NOTE, norm, noteBody, null);
    }

    final Matcher timerMatcher = TIMER_PATTERN.matcher(norm);
    if (timerMatcher.matches()) {
      Integer minutes = parseNumberToken(timerMatcher.group(1).trim());
      if (minutes != null && minutes >= 1 && minutes <= 1440) {
        return new ParsedCommand(Intent.SET_TIMER, norm, null, minutes);
      }
    }
    return new ParsedCommand(Intent.UNKNOWN, norm, null, null);
  }

  private static boolean matchesTime(String norm) {
    return norm.equals("what time is it")
        || norm.equals("what is the time")
        || norm.equals("tell me the time")
        || norm.equals("current time")
        || norm.equals("time");
  }

  private static boolean matchesDate(String norm) {
    return norm.equals("what is the date")
        || norm.equals("what date is it")
        || norm.equals("what is today's date")
        || norm.equals("what is todays date")
        || norm.equals("tell me the date")
        || norm.equals("current date")
        || norm.equals("date");
  }

  private static String stripPoliteWrappersPreservingCase(String text) {
    String working = text.trim();
    boolean changed = true;
    while (changed) {
      changed = false;
      String lower = working.toLowerCase(Locale.ROOT);
      for (String prefix : POLITE_PREFIXES) {
        if (lower.startsWith(prefix)) {
          working = working.substring(prefix.length()).trim();
          changed = true;
          break;
        }
      }
      if (!changed && lower.endsWith(" please")) {
        working = working.substring(0, working.length() - " please".length()).trim();
        changed = true;
      }
    }
    return working;
  }

  private static String extractNoteBody(String strippedOriginal, String lowerPrefix) {
    String cleanEnd = TRAILING_PUNCT.matcher(strippedOriginal).replaceAll("").trim();
    if (cleanEnd.length() <= lowerPrefix.length()) {
      return "";
    }
    return cleanEnd.substring(lowerPrefix.length()).trim();
  }

  /** Converts digits or English number words (`"five"`, `"twenty-five"`, `"thirty two"`) to int. */
  public static Integer parseNumberToken(String raw) {
    if (raw == null || raw.isBlank()) {
      return null;
    }
    String cleaned = raw.trim().toLowerCase(Locale.ROOT).replace('-', ' ');
    cleaned = MULTI_SPACE.matcher(cleaned).replaceAll(" ");
    if (cleaned.chars().allMatch(Character::isDigit)) {
      try {
        return Integer.parseInt(cleaned);
      } catch (NumberFormatException ex) {
        return null;
      }
    }
    Integer single = ONES.get(cleaned);
    if (single != null) {
      return single;
    }
    Integer tenOnly = TENS.get(cleaned);
    if (tenOnly != null) {
      return tenOnly;
    }
    String[] parts = cleaned.split(" ");
    if (parts.length == 2) {
      Integer tenPart = TENS.get(parts[0]);
      Integer onePart = ONES.get(parts[1]);
      if (tenPart != null && onePart != null && onePart >= 1 && onePart <= 9) {
        return tenPart + onePart;
      }
    }
    return null;
  }
}
