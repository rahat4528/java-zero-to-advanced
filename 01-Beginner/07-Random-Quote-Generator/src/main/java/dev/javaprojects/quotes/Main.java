package dev.javaprojects.quotes;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Scanner;

/** Console CLI for drawing non-repeating random quotes, browsing categories, and adding quotes. */
public final class Main {
  private static final System.Logger LOGGER = System.getLogger(Main.class.getName());

  private Main() {}

  /** Entry point accepting optional {@code --seed N} and {@code --file path} flags. */
  public static void main(String[] args) {
    long seed = System.nanoTime();
    boolean seeded = false;
    Path quotesPath = Path.of("quotes.txt");

    for (int i = 0; i < args.length; i++) {
      if ("--seed".equals(args[i]) && i + 1 < args.length) {
        try {
          seed = Long.parseLong(args[++i]);
          seeded = true;
        } catch (NumberFormatException ex) {
          System.err.println("Invalid --seed value: " + args[i]);
          System.exit(1);
          return;
        }
      } else if ("--file".equals(args[i]) && i + 1 < args.length) {
        quotesPath = Path.of(args[++i]);
      }
    }

    final Random random = new Random(seed);
    QuoteRepository repo;
    try {
      repo = QuoteRepository.openWithBundledDefaults(quotesPath);
    } catch (IOException ex) {
      LOGGER.log(System.Logger.Level.ERROR, "Failed to open quotes file", ex);
      System.err.println("Error loading quotes: " + ex.getMessage());
      System.exit(1);
      return;
    }

    System.out.println("=== Random Quote Generator ===");
    System.out.println(
        "Loaded "
            + repo.allQuotes().size()
            + " quote(s) from "
            + quotesPath.toAbsolutePath().normalize()
            + (seeded ? " (seed=" + seed + ")" : ""));
    for (String warning : repo.parseWarnings()) {
      System.out.println("Warning: " + warning);
    }

    ShuffleBag<Quote> allBag = buildBagOrNull(repo.allQuotes(), random);
    Map<String, ShuffleBag<Quote>> categoryBags = new HashMap<>();

    try (Scanner scanner = new Scanner(System.in, StandardCharsets.UTF_8)) {
      boolean running = true;
      while (running) {
        printMenu();
        if (!scanner.hasNextLine()) {
          break;
        }
        String choice = scanner.nextLine().trim();
        switch (choice) {
          case "1" -> {
            if (allBag == null) {
              System.out.println("No quotes available. Add a quote first.");
            } else {
              System.out.println("\n" + allBag.next().formatDisplay());
            }
          }
          case "2" -> {
            System.out.print("Enter category: ");
            if (!scanner.hasNextLine()) {
              running = false;
              break;
            }
            final String category = scanner.nextLine().trim();
            List<Quote> filtered = repo.byCategory(category);
            if (filtered.isEmpty()) {
              System.out.println("Unknown or empty category: '" + category + "'");
            } else {
              String key = category.toLowerCase(Locale.ROOT);
              ShuffleBag<Quote> bag =
                  categoryBags.computeIfAbsent(key, k -> new ShuffleBag<>(filtered, random));
              System.out.println("\n" + bag.next().formatDisplay());
            }
          }
          case "3" -> printCategories(repo.categoryCounts());
          case "4" -> {
            allBag = handleAddQuote(scanner, repo, random, categoryBags, allBag);
          }
          case "5", "q", "Q" -> running = false;
          default -> System.out.println("Unknown option. Choose 1-5.");
        }
      }
      System.out.println("Goodbye.");
    }
  }

  private static ShuffleBag<Quote> handleAddQuote(
      Scanner scanner,
      QuoteRepository repo,
      Random random,
      Map<String, ShuffleBag<Quote>> categoryBags,
      ShuffleBag<Quote> currentAllBag) {
    System.out.print("Category: ");
    final String category = scanner.hasNextLine() ? scanner.nextLine().trim() : "";
    System.out.print("Author [Anonymous]: ");
    String author = scanner.hasNextLine() ? scanner.nextLine().trim() : "";
    if (author.isEmpty()) {
      author = "Anonymous";
    }
    System.out.print("Quote text: ");
    String text = scanner.hasNextLine() ? scanner.nextLine().trim() : "";
    try {
      Quote added = repo.addQuote(category, author, text);
      System.out.println("Added: " + added.formatDisplay());
      categoryBags.remove(added.category().toLowerCase(Locale.ROOT));
      return buildBagOrNull(repo.allQuotes(), random);
    } catch (QuoteException | IOException ex) {
      System.out.println("Could not add quote: " + ex.getMessage());
      return currentAllBag;
    }
  }

  private static ShuffleBag<Quote> buildBagOrNull(List<Quote> list, Random random) {
    return list.isEmpty() ? null : new ShuffleBag<>(list, random);
  }

  private static void printCategories(Map<String, Integer> counts) {
    if (counts.isEmpty()) {
      System.out.println("No categories available.");
      return;
    }
    System.out.println("--- Categories ---");
    for (Map.Entry<String, Integer> entry : counts.entrySet()) {
      System.out.printf("%-18s (%d)%n", entry.getKey(), entry.getValue());
    }
  }

  private static void printMenu() {
    System.out.println("\n=== Random Quote Generator ===");
    System.out.println("1. Random quote (no repeats until cycle finishes)");
    System.out.println("2. Random quote by category");
    System.out.println("3. List categories with counts");
    System.out.println("4. Add a new quote");
    System.out.println("5. Exit");
    System.out.print("Choose option: ");
  }
}
