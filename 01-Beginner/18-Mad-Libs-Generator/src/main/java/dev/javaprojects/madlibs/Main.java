package dev.javaprojects.madlibs;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Scanner;

/** Console CLI for playing and saving Mad Libs stories from template files. */
public final class Main {
  private static final System.Logger LOGGER = System.getLogger(Main.class.getName());

  private Main() {}

  /** Runs Mad Libs Generator, supporting {@code --random-fill} and {@code --seed N}. */
  public static void main(String[] args) {
    boolean randomFill = false;
    long seed = System.nanoTime();
    Path templatesDir = Path.of("templates");
    Path storiesDir = Path.of("stories");

    for (int i = 0; i < args.length; i++) {
      switch (args[i]) {
        case "--random-fill" -> randomFill = true;
        case "--seed" -> {
          if (i + 1 >= args.length) {
            System.err.println("Missing seed value");
            System.exit(1);
            return;
          }
          seed = Long.parseLong(args[++i]);
        }
        case "--templates" -> templatesDir = Path.of(args[++i]);
        case "--stories" -> storiesDir = Path.of(args[++i]);
        default -> {
          System.err.println("Unknown flag: " + args[i]);
          System.exit(1);
          return;
        }
      }
    }

    List<Template> templates;
    try {
      templates = TemplateRepository.loadTemplates(templatesDir);
    } catch (IOException | TemplateParseException ex) {
      LOGGER.log(System.Logger.Level.ERROR, "Failed to load templates", ex);
      System.err.println("Template error: " + ex.getMessage());
      System.exit(1);
      return;
    }
    if (templates.isEmpty()) {
      System.err.println("No templates found.");
      System.exit(1);
      return;
    }

    final Random random = new Random(seed);
    System.out.println("=== Mad Libs Generator ===");
    System.out.println("Available templates:");
    for (int i = 0; i < templates.size(); i++) {
      System.out.printf("  %d. %s%n", i + 1, templates.get(i).name());
    }
    System.out.println("  r. Random template");

    try (Scanner scanner = new Scanner(System.in, StandardCharsets.UTF_8)) {
      Template chosen;
      if (randomFill) {
        chosen = templates.get(random.nextInt(templates.size()));
      } else {
        System.out.print("Pick template [1-" + templates.size() + " or r]: ");
        String pick = scanner.hasNextLine() ? scanner.nextLine().trim() : "r";
        chosen = selectTemplate(templates, pick, random);
      }

      System.out.println("\nSelected template: " + chosen.name());
      List<PlaceholderCollector.PromptSlot> slots = PlaceholderCollector.collect(chosen);
      Map<String, String> answers;
      if (randomFill) {
        answers = TemplateRepository.randomFill(slots, random);
      } else {
        answers = collectUserAnswers(scanner, slots);
      }

      String story = Renderer.render(chosen, answers);
      System.out.println("\n--- Your Story ---");
      System.out.println(story);

      Path saved = Renderer.saveStory(storiesDir, chosen.name(), story, Instant.now());
      System.out.println("Saved story to: " + saved.toAbsolutePath().normalize());
    } catch (IOException | TemplateParseException ex) {
      LOGGER.log(System.Logger.Level.ERROR, "Story generation failed", ex);
      System.err.println("Error: " + ex.getMessage());
      System.exit(1);
    }
  }

  private static Template selectTemplate(List<Template> templates, String pick, Random random) {
    if ("r".equalsIgnoreCase(pick) || pick.isEmpty()) {
      return templates.get(random.nextInt(templates.size()));
    }
    try {
      int idx = Integer.parseInt(pick) - 1;
      if (idx >= 0 && idx < templates.size()) {
        return templates.get(idx);
      }
    } catch (NumberFormatException ignored) {
      // Fallback to random
    }
    System.out.println("Invalid selection; choosing a random template.");
    return templates.get(random.nextInt(templates.size()));
  }

  private static Map<String, String> collectUserAnswers(
      Scanner scanner, List<PlaceholderCollector.PromptSlot> slots) {
    Map<String, String> answers = new LinkedHashMap<>();
    for (PlaceholderCollector.PromptSlot slot : slots) {
      while (true) {
        System.out.print(slot.promptText() + ": ");
        if (!scanner.hasNextLine()) {
          throw new TemplateParseException("Unexpected end of input");
        }
        try {
          String val = Renderer.validateAnswer(scanner.nextLine());
          answers.put(slot.slotKey(), val);
          break;
        } catch (TemplateParseException ex) {
          System.out.println(ex.getMessage() + " Please enter a word.");
        }
      }
    }
    return answers;
  }
}
