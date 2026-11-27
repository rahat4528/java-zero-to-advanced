package dev.javaprojects.resumebuilder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Scanner;

/** CLI entry point for {@code 13-Resume-Builder-Tool}. */
public final class Main {
  private Main() {}

  /** Supports {@code --wizard}, {@code --render <json>}, and {@code --demo}. */
  public static void main(String[] args) {
    if (args.length == 0) {
      printUsage();
      return;
    }

    boolean wizard = false;
    boolean demo = false;
    Path renderInput = null;
    Path outPath = null;
    Path saveJsonPath = Path.of("resume_profile.json");
    String format = "html";
    String template = "modern";

    for (int i = 0; i < args.length; i++) {
      switch (args[i]) {
        case "--wizard" -> wizard = true;
        case "--demo" -> demo = true;
        case "--render" -> renderInput = Path.of(requireNext(args, ++i, "--render"));
        case "-o", "--out" -> outPath = Path.of(requireNext(args, ++i, "-o"));
        case "--save-json" -> saveJsonPath = Path.of(requireNext(args, ++i, "--save-json"));
        case "--format" -> format = requireNext(args, ++i, "--format").toLowerCase(Locale.ROOT);
        case "--template" ->
            template = requireNext(args, ++i, "--template").toLowerCase(Locale.ROOT);
        case "--help", "-h" -> {
          printUsage();
          return;
        }
        default -> {
          System.err.println("Unknown option: " + args[i]);
          System.exit(1);
          return;
        }
      }
    }

    try {
      if (demo) {
        runDemo();
        return;
      }
      if (wizard) {
        try (Scanner scanner = new Scanner(System.in, StandardCharsets.UTF_8)) {
          ResumeProfile profile = new Wizard(scanner, System.out).collectProfile();
          ProfileStore.saveJson(profile, saveJsonPath);
          printWarnings(profile);
          Renderer renderer = buildRenderer(format, template);
          String rendered = renderer.render(profile);
          if (outPath != null) {
            writeOutput(outPath, rendered);
            System.out.println("Saved JSON to " + saveJsonPath + " and rendered to " + outPath);
          } else {
            System.out.println("Saved JSON to " + saveJsonPath);
            System.out.print(rendered);
          }
        }
        return;
      }
      if (renderInput != null) {
        ResumeProfile profile = ProfileStore.loadJson(renderInput);
        printWarnings(profile);
        String rendered = buildRenderer(format, template).render(profile);
        if (outPath != null) {
          writeOutput(outPath, rendered);
          System.out.println("Rendered " + format + " output to " + outPath);
        } else {
          System.out.print(rendered);
        }
        return;
      }
      printUsage();
    } catch (ResumeException | IOException ex) {
      System.err.println("Resume error: " + ex.getMessage());
      System.exit(1);
    }
  }

  private static Renderer buildRenderer(String format, String template) {
    return switch (format) {
      case "md", "markdown" -> new MarkdownRenderer();
      case "txt", "text" -> new TextRenderer();
      case "html" -> new HtmlRenderer(template);
      default ->
          throw new ResumeException(
              "Unknown output format '" + format + "' (expected html, md, or text)");
    };
  }

  private static void printWarnings(ResumeProfile profile) {
    List<String> warnings = Validator.validate(profile);
    if (!warnings.isEmpty()) {
      System.err.println("Validation warnings:");
      for (String w : warnings) {
        System.err.println(" - " + w);
      }
    }
  }

  private static void writeOutput(Path outPath, String content) throws IOException {
    Path parent = outPath.toAbsolutePath().normalize().getParent();
    if (parent != null) {
      Files.createDirectories(parent);
    }
    Files.writeString(outPath, content, StandardCharsets.UTF_8);
  }

  private static String requireNext(String[] args, int index, String flag) {
    if (index >= args.length) {
      throw new ResumeException("Missing argument after " + flag);
    }
    return args[index];
  }

  private static void runDemo() {
    ResumeProfile sample =
        new ResumeProfile(
            new ResumeProfile.PersonalInfo(
                "Elena Vance",
                "Senior Systems Engineer",
                "elena.vance@example.invalid",
                "+1-555-0148",
                "Austin, TX",
                "https://example.invalid/elena"),
            "Backend engineer focused on JVM reliability and storage tooling.",
            List.of(
                new ResumeProfile.ExperienceItem(
                    "Northstar Data",
                    "Staff Java Engineer",
                    "2022-03",
                    "Present",
                    List.of(
                        "Reduced tail ingestion latency by 38% across batch workers.",
                        "Migrated billing pipelines to integer minor units cleanly.")),
                new ResumeProfile.ExperienceItem(
                    "Harbor Systems",
                    "Software Engineer",
                    "2019-06",
                    "2022-02",
                    List.of("Built embedded SQLite sync daemons across edge sensors."))),
            List.of(
                new ResumeProfile.EducationItem(
                    "State Polytechnic", "B.S. Computer Science", "2015", "2019")),
            List.of("Java 21", "SQLite", "TCP/HTTP", "JUnit 5"),
            List.of(
                new ResumeProfile.ProjectItem(
                    "LogCompact", "Streaming log index tool", "https://example.invalid/log")),
            List.of(
                new ResumeProfile.LanguageItem("English", "Native"),
                new ResumeProfile.LanguageItem("Spanish", "Conversational")));

    System.out.println("Validation warnings: " + Validator.validate(sample).size());
    System.out.println("--- MARKDOWN DEMO ---");
    System.out.print(new MarkdownRenderer().render(sample));
    System.out.println("--- CLASSIC HTML EXCERPT ---");
    String html = new HtmlRenderer("classic").render(sample);
    System.out.println("HTML length=" + html.length() + " chars (contains header="
        + html.contains("<h1>Elena Vance</h1>") + ")");
  }

  private static void printUsage() {
    String msg =
        """
        Usage:
          resume --wizard [--save-json profile.json] [--format html|md|text] [-o out]
          resume --render <profile.json> [--format html|md|text]
                 [--template classic|modern|compact] [-o out]
          resume --demo
        """;
    System.out.println(msg);
  }
}
