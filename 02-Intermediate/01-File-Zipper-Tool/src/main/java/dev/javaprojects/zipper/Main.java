package dev.javaprojects.zipper;

import java.io.IOException;
import java.util.List;
import java.util.Locale;

/** CLI entry point for {@code 01-File-Zipper-Tool}. */
public final class Main {
  private static final System.Logger LOGGER = System.getLogger(Main.class.getName());

  private Main() {}

  /** Executes {@code create}, {@code extract}, {@code list}, {@code test}, or prints usage. */
  public static void main(String[] args) {
    CliParser.Command command;
    try {
      command = CliParser.parse(args);
    } catch (ZipperException ex) {
      System.err.println("Error: " + ex.getMessage());
      printUsage();
      System.exit(1);
      return;
    }

    ProgressReporter reporter = ProgressReporter.console(System.out);
    try {
      switch (command) {
        case CliParser.HelpCommand() -> printUsage();
        case CliParser.CreateCommand(var out, var inputs, int level, boolean force) -> {
          int count = ArchiveWriter.create(out, inputs, level, force, reporter);
          System.out.printf(
              Locale.ROOT, "Created %s (%d entries, level %d)%n", out, count, level);
        }
        case CliParser.ExtractCommand(var archive, var dir, boolean force) -> {
          int count = ArchiveReader.extract(archive, dir, force, reporter);
          System.out.printf(Locale.ROOT, "Extracted %d entries to %s%n", count, dir);
        }
        case CliParser.ListCommand(var archive) -> {
          List<ArchiveEntryInfo> entries = ArchiveReader.list(archive);
          System.out.printf(
              Locale.ROOT, "%-12s %-12s %-10s %s%n", "SIZE", "COMPRESSED", "CRC32", "NAME");
          for (ArchiveEntryInfo item : entries) {
            System.out.printf(
                Locale.ROOT,
                "%-12d %-12d %08X   %s%n",
                item.size(),
                item.compressedSize(),
                item.crc(),
                item.name());
          }
          System.out.printf(Locale.ROOT, "Total entries: %d%n", entries.size());
        }
        case CliParser.TestCommand(var archive) -> {
          ArchiveReader.IntegrityReport report = ArchiveReader.test(archive, reporter);
          System.out.printf(
              Locale.ROOT,
              "OK: %d entries tested, %d uncompressed bytes verified.%n",
              report.entryCount(),
              report.verifiedBytes());
        }
      }
    } catch (ZipperException | IOException ex) {
      LOGGER.log(System.Logger.Level.ERROR, "Zipper operation failed", ex);
      System.err.println("Failure: " + ex.getMessage());
      System.exit(1);
    }
  }

  private static void printUsage() {
    System.out.println(
        """
        Usage:
          zipper create <out.zip> <paths...> [-l 0..9] [--force]
          zipper extract <zip> [-o dir] [--force]
          zipper list <zip>
          zipper test <zip>
        """);
  }
}
