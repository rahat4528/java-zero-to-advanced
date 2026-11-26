package dev.javaprojects.weather;

import java.util.Locale;
import java.util.Objects;

/** Formats a {@link WeatherReport} into readable CLI output in metric or imperial units. */
public final class ReportFormatter {
  private ReportFormatter() {}

  /** Renders current weather conditions and the 5-day forecast table in {@code units}. */
  public static String format(WeatherReport report, Units units) {
    Objects.requireNonNull(report, "report must not be null");
    Objects.requireNonNull(units, "units must not be null");
    StringBuilder sb = new StringBuilder();
    if (!report.fallbackNotice().isBlank()) {
      sb.append(report.fallbackNotice()).append('\n');
    }
    GeoLocation loc = report.location();
    sb.append(
        String.format(
            Locale.ROOT,
            "%s (lat %.4f, lon %.4f, tz %s)%n",
            loc.displayLabel(),
            loc.latitude(),
            loc.longitude(),
            loc.timezone()));
    sb.append("------------------------------------------------------------\n");
    sb.append(
        String.format(
            Locale.ROOT,
            "Condition  : %s (WMO %d)%n",
            report.condition(),
            report.weatherCode()));
    sb.append(
        String.format(
            Locale.ROOT,
            "Temp       : %.1f %s (Feels like %.1f %s)%n",
            units.convertTemp(report.tempC()),
            units.tempSymbol(),
            units.convertTemp(report.feelsLikeC()),
            units.tempSymbol()));
    sb.append(String.format(Locale.ROOT, "Humidity   : %d%%%n", report.humidityPct()));
    sb.append(
        String.format(
            Locale.ROOT,
            "Wind       : %.1f %s%n",
            units.convertWind(report.windKmh()),
            units.windSymbol()));
    sb.append("\n5-Day Forecast:\n");
    for (DailyForecast day : report.daily()) {
      sb.append(
          String.format(
              Locale.ROOT,
              "  %s | %-24s | Min %5.1f %s | Max %5.1f %s | Precip %3d%%%n",
              day.date(),
              day.condition(),
              units.convertTemp(day.minTempC()),
              units.tempSymbol(),
              units.convertTemp(day.maxTempC()),
              units.tempSymbol(),
              day.precipProbabilityPct()));
    }
    return sb.toString();
  }
}
