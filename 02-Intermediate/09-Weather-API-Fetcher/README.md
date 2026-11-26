# 09-Weather-API-Fetcher

A Java 21 Open-Meteo CLI weather client using `java.net.http.HttpClient`, Jackson JSON parsing, exponential-backoff retries (`429`/`5xx`/timeouts), interactive ambiguous-city selection, WMO weather-code mapping, unit switching (`metric`/`imperial`), and a 10-minute JSON cache with stale offline fallback.

---

## 1. Overview
**09-Weather-API-Fetcher** resolves city queries via the Open-Meteo Geocoding API (no API key required) and retrieves current weather conditions plus a 5-day daily forecast via `/v1/forecast`. A `HttpGateway` interface decouples live JDK HTTP calls (`JdkHttpGateway`) from deterministic offline tests backed by real captured Open-Meteo JSON fixtures.

---

## 2. Problem Statement
Weather CLI scripts frequently hardcode single city matches, crash when Open-Meteo returns `429`/transient `5xx` errors, expose raw numeric WMO codes, or fail completely when temporarily offline despite having recent forecast data on disk.

---

## 3. Objectives
- Abstract HTTP transport behind `HttpGateway` with explicit connect (`5 s`) and request (`8 s`) timeouts and TLS verification enabled.
- Retry `429`, `5xx`, and `IOException` failures up to 3 times (`MAX_RETRIES = 3`) using exponential backoff (`RetryHttpExecutor`).
- Parse real Open-Meteo geocoding and forecast payloads (`GeocodingService`, `ForecastService`), convert WMO codes (`WeatherCodeMap`), and switch cleanly between metric (`°C`, `km/h`) and imperial (`°F`, `mph`) display units.
- Cache forecasts as JSON (`WeatherCache`) with a 10-minute `Clock`-checked TTL and serve stale cached forecasts with an explicit offline notice when live requests fail.

---

## 4. Features
- **Open-Meteo Geocoding & Disambiguation**: Offers numbered selection when multiple cities match (or direct `--pick N` selection).
- **Current + 5-Day Forecast (`ForecastService`)**: Displays temperature, feels-like, humidity, wind speed, WMO condition description, and 5-day min/max/precipitation table.
- **10-Minute JSON Cache + Offline Fallback**: Skips network calls within 10 minutes of fetch and falls back with a warning banner when offline after expiry.
- **Resilient Retries**: Exponential backoff (`500ms -> 1s -> 2s`) tested cleanly offline with `FakeHttpGateway`.

---

## 5. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — `GeoLocation`, `DailyForecast`, `WeatherReport`, `HttpGateway.Response` records, switch expressions, text blocks.
- **HTTP Client**: JDK `java.net.http.HttpClient` (`JdkHttpGateway`).
- **JSON Parsing & Cache**: Jackson (`com.fasterxml.jackson.databind:jackson-databind:2.23.0`) — required by spec to parse Open-Meteo API JSON and persist cached reports.
- **Packaging & Quality**: `maven-shade-plugin` (`3.6.2`), JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Internet / External Service Required**: Yes for live Open-Meteo queries (tests run 100% offline using captured Open-Meteo fixtures).

---

## 6. Folder Structure
```text
09-Weather-API-Fetcher/
├── config/checkstyle.xml
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/java/dev/javaprojects/weather/
    │   ├── DailyForecast.java
    │   ├── ForecastService.java
    │   ├── GeoLocation.java
    │   ├── GeocodingService.java
    │   ├── HttpGateway.java
    │   ├── JdkHttpGateway.java
    │   ├── Main.java
    │   ├── ReportFormatter.java
    │   ├── RetryHttpExecutor.java
    │   ├── Units.java
    │   ├── WeatherCache.java
    │   ├── WeatherCodeMap.java
    │   ├── WeatherException.java
    │   └── WeatherReport.java
    └── test/
        ├── java/dev/javaprojects/weather/
        │   └── WeatherFetcherTest.java
        └── resources/fixtures/
            ├── forecast_london.json
            └── geocode_london.json
```

---

## 7. Prerequisites
- **JDK 21+** (`java` and `javac`)
- Internet access to `geocoding-api.open-meteo.com` and `api.open-meteo.com` for live uncached queries (no API key required)

---

## 8. Build and Run

### Windows (PowerShell / CMD)
```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp clean verify -Pquality
java -jar target\weather-api-fetcher-1.0.0.jar "London" --pick 1
java -jar target\weather-api-fetcher-1.0.0.jar "London" --pick 1 --units imperial
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/weather-api-fetcher-1.0.0.jar "London" --pick 1
java -jar target/weather-api-fetcher-1.0.0.jar "London" --pick 1 --units imperial
```

---

## 9. Testing Instructions
```bash
./mvnw -B -ntp clean verify -Pquality
```
All JUnit 5 tests run completely offline without hitting external endpoints. JaCoCo line coverage across core domain/parsing/retry/cache classes (`Main` and `JdkHttpGateway` excluded) is `325/370` lines (`87.8%`; `325/388`, `83.8%` across all non-`Main` classes). Tests verify real Open-Meteo fixture parsing, unit conversion, unknown city & malformed JSON errors, `429 -> 500 -> 200` exponential retry sequencing, and 10-minute cache TTL + stale offline fallback.

---

## 10. Demo Evidence
Captured from live invocations of `target\weather-api-fetcher-1.0.0.jar` against real Open-Meteo APIs (on Windows PowerShell default console encoding):

```text
> java -jar target\weather-api-fetcher-1.0.0.jar "London" --pick 1 --cache-dir ...
London, England, United Kingdom (lat 51.5085, lon -0.1257, tz Europe/London)
------------------------------------------------------------
Condition  : Overcast (WMO 3)
Temp       : 5.6 C (Feels like 1.8 C)
Humidity   : 77%
Wind       : 13.7 km/h

5-Day Forecast:
  2026-11-25 | Overcast                 | Min   3.7 C | Max   6.2 C | Precip   0%
  2026-11-26 | Overcast                 | Min   2.5 C | Max   5.9 C | Precip   0%
  2026-11-27 | Overcast                 | Min   1.4 C | Max   5.1 C | Precip  25%
  2026-11-28 | Light drizzle            | Min   3.1 C | Max   9.2 C | Precip  44%
  2026-11-29 | Fog                      | Min   6.4 C | Max   9.2 C | Precip  47%

> java -jar target\weather-api-fetcher-1.0.0.jar "London" --pick 1 --units imperial --cache-dir ...
Serving cached forecast from 2026-11-25T19:17:21.498158600Z
London, England, United Kingdom (lat 51.5085, lon -0.1257, tz Europe/London)
------------------------------------------------------------
Condition  : Overcast (WMO 3)
Temp       : 42.1 F (Feels like 35.2 F)
Humidity   : 77%
Wind       : 8.5 mph
...

> java -jar target\weather-api-fetcher-1.0.0.jar "XyzzyNoSuchCity99999" --cache-dir ...
Weather error: No matching city found for: XyzzyNoSuchCity99999
(Exit code: 1)
```

---

## 11. Known Limitations
- On older Windows terminals not configured for UTF-8 (`chcp 65001`), the degree symbol (`°`) in `°C`/`°F` renders as a replacement glyph unless `-Dfile.encoding=UTF-8` and UTF-8 console output are active.
- Cached responses key on normalized city query + candidate selection index (`--pick`); if Open-Meteo changes city ranking order across weeks, clearing `--cache-dir` refreshes the selection.

---

## 12. Testing Status
- **Built**: Yes (`maven.compiler.release=21` compiled with `JBR-25.0.2`, `-Xlint:all -Werror`, zero warnings; Checkstyle + SpotBugs `-Pquality` passed with 0 findings).
- **Run**: Yes (live Open-Meteo geocoding + forecast lookup for London, cached imperial re-render, and unknown-city error exit `1`).
- **Tested**: 3 / 3 JUnit 5 tests passed (0 failed, 0 skipped), offline via committed Open-Meteo JSON fixtures + `FakeHttpGateway`.
- **Unverified**: Live interactive keyboard number prompt when `--pick` is omitted (non-interactive EOF fallback is tested via `--pick 1`; automated `Scanner` prompt requires TTY stdin).
