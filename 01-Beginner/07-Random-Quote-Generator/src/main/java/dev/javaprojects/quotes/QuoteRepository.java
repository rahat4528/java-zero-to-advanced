package dev.javaprojects.quotes;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/** Loads, validates, queries, and appends quotes stored in {@code category|author|text} format. */
public final class QuoteRepository {
  private final Path storagePath;
  private final List<Quote> quotes = new ArrayList<>();
  private final List<String> parseWarnings = new ArrayList<>();

  /** Creates a repository bound to {@code storagePath} and loads quotes if present. */
  public QuoteRepository(Path storagePath) throws IOException {
    this.storagePath = Objects.requireNonNull(storagePath, "storagePath must not be null");
    load();
  }

  /** Parses raw quote file text (skipping {@code #} comments) and tracks line warnings. */
  public static ParseResult parseText(String content) {
    Objects.requireNonNull(content, "content must not be null");
    List<Quote> parsed = new ArrayList<>();
    List<String> warnings = new ArrayList<>();
    String[] lines = content.split("\\R", -1);
    for (int i = 0; i < lines.length; i++) {
      int lineNumber = i + 1;
      String trimmed = lines[i].trim();
      if (trimmed.isEmpty() || trimmed.startsWith("#")) {
        continue;
      }
      String[] parts = trimmed.split("\\|", -1);
      if (parts.length != 3) {
        warnings.add("Line " + lineNumber + ": expected 3 pipe-separated fields");
        continue;
      }
      try {
        Quote quote = new Quote(parts[0], parts[1], parts[2]);
        if (containsDuplicateText(parsed, quote.text())) {
          warnings.add("Line " + lineNumber + ": duplicate quote text skipped");
          continue;
        }
        parsed.add(quote);
      } catch (QuoteException ex) {
        warnings.add("Line " + lineNumber + ": " + ex.getMessage());
      }
    }
    return new ParseResult(List.copyOf(parsed), List.copyOf(warnings));
  }

  /**
   * Initializes {@code targetPath} with bundled default quotes when {@code targetPath} does not
   * yet exist, or loads directly from {@code targetPath}.
   */
  public static QuoteRepository openWithBundledDefaults(Path targetPath) throws IOException {
    Objects.requireNonNull(targetPath, "targetPath must not be null");
    if (!Files.exists(targetPath)) {
      try (InputStream in = QuoteRepository.class.getResourceAsStream("/quotes.txt")) {
        if (in != null) {
          Path parent = targetPath.toAbsolutePath().getParent();
          if (parent != null) {
            Files.createDirectories(parent);
          }
          Files.write(targetPath, in.readAllBytes());
        }
      }
    }
    return new QuoteRepository(targetPath);
  }

  /** Reloads quotes from {@code storagePath}; a missing file yields an empty list cleanly. */
  public void load() throws IOException {
    quotes.clear();
    parseWarnings.clear();
    if (!Files.exists(storagePath)) {
      return;
    }
    String raw = Files.readString(storagePath, StandardCharsets.UTF_8);
    ParseResult result = parseText(raw);
    quotes.addAll(result.quotes());
    parseWarnings.addAll(result.warnings());
  }

  /** Appends a validated quote to memory and the backing file, rejecting duplicate quote text. */
  public Quote addQuote(String category, String author, String text) throws IOException {
    Quote quote = new Quote(category, author, text);
    if (containsDuplicateText(quotes, quote.text())) {
      throw new QuoteException("Duplicate quote already exists in collection");
    }
    Path parent = storagePath.toAbsolutePath().getParent();
    if (parent != null) {
      Files.createDirectories(parent);
    }
    boolean needsLeadingNewline = Files.exists(storagePath) && endsWithoutNewline(storagePath);
    String line = (needsLeadingNewline ? "\n" : "") + quote.toStorageLine() + "\n";
    Files.writeString(
        storagePath,
        line,
        StandardCharsets.UTF_8,
        StandardOpenOption.CREATE,
        StandardOpenOption.APPEND);
    quotes.add(quote);
    return quote;
  }

  /** Returns all loaded quotes. */
  public List<Quote> allQuotes() {
    return List.copyOf(quotes);
  }

  /** Returns all quotes matching {@code category} case-insensitively. */
  public List<Quote> byCategory(String category) {
    Objects.requireNonNull(category, "category must not be null");
    String needle = category.trim().toLowerCase(Locale.ROOT);
    List<Quote> matched = new ArrayList<>();
    for (Quote q : quotes) {
      if (q.category().toLowerCase(Locale.ROOT).equals(needle)) {
        matched.add(q);
      }
    }
    return List.copyOf(matched);
  }

  /** Returns ordered map of category name to quote count. */
  public Map<String, Integer> categoryCounts() {
    Map<String, Integer> counts = new LinkedHashMap<>();
    for (Quote q : quotes) {
      counts.merge(q.category(), 1, Integer::sum);
    }
    return Map.copyOf(counts);
  }

  /** Returns line-level parse warnings from the last load. */
  public List<String> parseWarnings() {
    return List.copyOf(parseWarnings);
  }

  private static boolean containsDuplicateText(List<Quote> list, String text) {
    String normalized = text.trim().toLowerCase(Locale.ROOT);
    for (Quote q : list) {
      if (q.text().toLowerCase(Locale.ROOT).equals(normalized)) {
        return true;
      }
    }
    return false;
  }

  private static boolean endsWithoutNewline(Path file) throws IOException {
    long size = Files.size(file);
    if (size == 0L) {
      return false;
    }
    byte[] all = Files.readAllBytes(file);
    return all[all.length - 1] != '\n';
  }

  /** Result of parsing quote text into valid quotes and line warnings. */
  public record ParseResult(List<Quote> quotes, List<String> warnings) {}
}
