package dev.javaprojects.zipper;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Parser for {@code create}, {@code extract}, {@code list}, and {@code test} CLI commands. */
public final class CliParser {
  private CliParser() {}

  /** Parsed command variant. */
  public sealed interface Command
      permits CreateCommand, ExtractCommand, ListCommand, TestCommand, HelpCommand {}

  /** Command to create a ZIP archive from files/directories. */
  public record CreateCommand(Path outputZip, List<Path> inputs, int level, boolean force)
      implements Command {
    /** Validates fields defensively. */
    public CreateCommand {
      Objects.requireNonNull(outputZip, "outputZip must not be null");
      inputs = List.copyOf(Objects.requireNonNull(inputs, "inputs must not be null"));
    }
  }

  /** Command to extract entries from a ZIP archive. */
  public record ExtractCommand(Path archive, Path outputDir, boolean force) implements Command {
    /** Validates required paths. */
    public ExtractCommand {
      Objects.requireNonNull(archive, "archive must not be null");
      Objects.requireNonNull(outputDir, "outputDir must not be null");
    }
  }

  /** Command to list entries inside a ZIP archive. */
  public record ListCommand(Path archive) implements Command {
    /** Validates required path. */
    public ListCommand {
      Objects.requireNonNull(archive, "archive must not be null");
    }
  }

  /** Command to verify ZIP integrity by reading all entries and CRCs. */
  public record TestCommand(Path archive) implements Command {
    /** Validates required path. */
    public TestCommand {
      Objects.requireNonNull(archive, "archive must not be null");
    }
  }

  /** Command to display CLI usage help. */
  public record HelpCommand() implements Command {}

  /** Parses CLI arguments into a strongly typed {@link Command}. */
  public static Command parse(String[] args) {
    if (args == null || args.length == 0) {
      return new HelpCommand();
    }
    int offset = "zipper".equals(args[0]) ? 1 : 0;
    if (offset >= args.length) {
      return new HelpCommand();
    }
    String sub = args[offset];
    return switch (sub) {
      case "--help", "-h", "help" -> new HelpCommand();
      case "create" -> parseCreate(args, offset + 1);
      case "extract" -> parseExtract(args, offset + 1);
      case "list" -> parseSingleArchive(args, offset + 1, true);
      case "test" -> parseSingleArchive(args, offset + 1, false);
      default -> throw new ZipperException("Unknown command: " + sub);
    };
  }

  private static CreateCommand parseCreate(String[] args, int start) {
    int level = 6;
    boolean force = false;
    List<String> positionals = new ArrayList<>();
    for (int i = start; i < args.length; i++) {
      String token = args[i];
      if ("-l".equals(token) || "--level".equals(token)) {
        if (i + 1 >= args.length) {
          throw new ZipperException("Missing value after " + token);
        }
        level = parseLevel(args[++i]);
      } else if ("--force".equals(token) || "-f".equals(token)) {
        force = true;
      } else if (token.startsWith("-")) {
        throw new ZipperException("Unknown option for create: " + token);
      } else {
        positionals.add(token);
      }
    }
    if (positionals.size() < 2) {
      throw new ZipperException("Usage: create <out.zip> <paths...> [-l 0..9] [--force]");
    }
    Path outZip = Path.of(positionals.get(0));
    List<Path> inputs = new ArrayList<>();
    for (int i = 1; i < positionals.size(); i++) {
      inputs.add(Path.of(positionals.get(i)));
    }
    return new CreateCommand(outZip, inputs, level, force);
  }

  private static ExtractCommand parseExtract(String[] args, int start) {
    Path outputDir = Path.of(".");
    boolean force = false;
    List<String> positionals = new ArrayList<>();
    for (int i = start; i < args.length; i++) {
      String token = args[i];
      if ("-o".equals(token) || "--output".equals(token)) {
        if (i + 1 >= args.length) {
          throw new ZipperException("Missing directory after " + token);
        }
        outputDir = Path.of(args[++i]);
      } else if ("--force".equals(token) || "-f".equals(token)) {
        force = true;
      } else if (token.startsWith("-")) {
        throw new ZipperException("Unknown option for extract: " + token);
      } else {
        positionals.add(token);
      }
    }
    if (positionals.size() != 1) {
      throw new ZipperException("Usage: extract <zip> [-o dir] [--force]");
    }
    return new ExtractCommand(Path.of(positionals.get(0)), outputDir, force);
  }

  private static Command parseSingleArchive(String[] args, int start, boolean isList) {
    if (args.length - start != 1) {
      String cmd = isList ? "list" : "test";
      throw new ZipperException("Usage: " + cmd + " <zip>");
    }
    Path archive = Path.of(args[start]);
    return isList ? new ListCommand(archive) : new TestCommand(archive);
  }

  private static int parseLevel(String raw) {
    try {
      int level = Integer.parseInt(raw);
      if (level < 0 || level > 9) {
        throw new ZipperException("Compression level must be between 0 and 9: " + level);
      }
      return level;
    } catch (NumberFormatException ex) {
      throw new ZipperException("Invalid compression level: " + raw, ex);
    }
  }
}
