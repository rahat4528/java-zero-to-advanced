package dev.javaprojects.weather;

import java.time.LocalDate;

/** Single day entry inside the 5-day weather forecast stored in canonical metric units. */
public record DailyForecast(
    LocalDate date,
    int weatherCode,
    String condition,
    double minTempC,
    double maxTempC,
    int precipProbabilityPct) {}
