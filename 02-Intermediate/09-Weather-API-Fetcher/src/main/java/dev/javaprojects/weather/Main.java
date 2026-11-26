package dev.javaprojects.weather;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Locale;
import java.util.Scanner;

/** CLI entry point for {@code 09-Weather-API-Fetcher} querying Open-Meteo (or offline cache). */
public final class Main {
  private Main() {}

  /** Parses city query and flags ({@code --units}, {@code --pick}, {@code --cache-dir}). */
  public static void main(String[] args) {
    if (args.length == 0) {
      printUsage();
      return;
    }

    String city = null;
    Units units = Units.METRIC;
    Integer pick = null;
    Path cacheDir = Path.of(System.getProperty("user.home"), ".weather-fetcher-cache");

    for (int i = 0; i < args.length; i++) {
      switch (args[i]) {
        case "--units" -> {
          if (i + 1 >= args.length) {
            System.err.println("Missing units value after --units");
            System.exit(1);
            return;
          }
          units = Units.parse(args[++i]);
        }
        case "--pick" -> {
          if (i + 1 >= args.length) {
            System.err.println("Missing candidate number after --pick");
            System.exit(1);
            return;
          }
          pick = parsePositiveInt(args[++i]);
        }
        case "--cache-dir" -> {
          if (i + 1 >= args.length) {
            System.err.println("Missing path after --cache-dir");
            System.exit(1);
            return;
          }
          cacheDir = Path.of(args[++i]);
        }
        case "--help", "-h" -> {
          printUsage();
          return;
        }
        default -> {
          if (args[i].startsWith("-")) {
            System.err.println("Unknown option: " + args[i]);
            System.exit(1);
            return;
          }
          city = args[i];
        }
      }
    }

    if (city == null || city.isBlank()) {
      System.err.println("City name is required.");
      printUsage();
      System.exit(1);
      return;
    }

    try {
      Clock clock = Clock.systemUTC();
      RetryHttpExecutor executor = new RetryHttpExecutor(new JdkHttpGateway());
      GeocodingService geo = new GeocodingService(executor);
      WeatherCache cache = new WeatherCache(cacheDir, clock);
      ForecastService forecast = new ForecastService(geo, executor, cache, clock);

      WeatherReport report =
          forecast.getForecastForCity(city, pick, Main::promptCandidateChoice);
      System.out.print(ReportFormatter.format(report, units));
    } catch (WeatherException ex) {
      System.err.println("Weather error: " + ex.getMessage());
      System.exit(1);
    }
  }

  private static GeoLocation promptCandidateChoice(List<GeoLocation> candidates) {
    System.out.println("Multiple locations found:");
    for (int i = 0; i < candidates.size(); i++) {
      GeoLocation loc = candidates.get(i);
      System.out.printf(
          Locale.ROOT,
          "  %d) %s (%.4f, %.4f)%n",
          i + 1,
          loc.displayLabel(),
          loc.latitude(),
          loc.longitude());
    }
    System.out.print("Select location [1-" + candidates.size() + "]: ");
    Scanner scanner = new Scanner(System.in, StandardCharsets.UTF_8);
    if (!scanner.hasNextLine()) {
      throw new WeatherException("Ambiguous city requires selection (--pick N)");
    }
    String raw = scanner.nextLine().trim();
    int choice = parsePositiveInt(raw);
    if (choice < 1 || choice > candidates.size()) {
      throw new WeatherException("Invalid city choice: " + choice);
    }
    return candidates.get(choice - 1);
  }

  private static int parsePositiveInt(String raw) {
    try {
      int v = Integer.parseInt(raw.trim());
      if (v <= 0) {
        throw new WeatherException("Expected positive integer, got: " + raw);
      }
      return v;
    } catch (NumberFormatException ex) {
      throw new WeatherException("Expected integer, got: " + raw, ex);
    }
  }

  private static void printUsage() {
    String msg =
        """
        Usage:
          weather <city> [--units metric|imperial] [--pick N] [--cache-dir <dir>]
        """;
    System.out.println(msg);
  }
}
