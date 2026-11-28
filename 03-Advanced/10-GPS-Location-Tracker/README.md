# 10-GPS-Location-Tracker

A Java 21 NMEA 0183 (`GGA` + `RMC`) GPS tracker and telemetry analyzer featuring a pluggable `PositionSource` abstraction (`Serial` via `jSerialComm`, `TCP`, `File`, and `Simulator`), XOR checksum validation, WGS-84 Haversine distance calculation, smoothed elevation climb and stationary-drift filtering, circular geofence transitions, GPX 1.1 (`XMLStreamWriter`) / CSV / SVG exports, and a Swing track viewer supporting `1x` / `10x` replay.

---

## 1. Overview & Architecture
**10-GPS-Location-Tracker** separates hardware/network NMEA acquisition (`PositionSource`, `PositionSources`), strict sentence decoding (`NmeaParser`), kinematics analytics (`TrackAnalytics`, `GeofenceMonitor`), and vector/XML serialization (`TrackExporter`) from the Swing visualization frame (`GpsTrackerFrame`). See [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) for data flow and hardware boundary notes.

---

## 2. Problem Statement
Raw GPS receivers emit noisy altitude oscillations and coordinate jitter even while parked, mix GGA altitude/satellite updates with RMC speed/date messages, require XOR checksum validation to drop truncated serial lines, and often tie UI logic directly to physical COM ports that cannot be automated in tests.

---

## 3. Objectives
- Abstract telemetry behind `PositionSource` supporting serial UART/USB (`com.fazecast:jSerialComm`), TCP NMEA streams, recorded file replay (`1x` / `10x` / instant), and deterministic synthetic simulation.
- Validate `$...*XX` NMEA 0183 XOR checksums and reject void (`V`) or zero-quality fixes.
- Compute accurate WGS-84 Haversine distances (`London -> Paris` ~`343.6 km`, within `±0.5%`).
- Filter stationary drift (`speed < 0.5 m/s` sustained `>= 10s`) and smooth sawtooth elevation spikes with a 3-point moving average plus `1.0 m` hysteresis.
- Monitor circular geofences (`ENTER` / `EXIT`) and export GPX 1.1 (`javax.xml.stream.XMLStreamWriter`), CSV, and equirectangular SVG plots.

---

## 4. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — StAX `XMLStreamWriter`, records, switch expressions, sockets.
- **Serial Hardware Library**: `com.fazecast:jSerialComm:2.11.4` for COM/TTY GPS enumeration and stream reading.
- **UI**: Swing (`GpsTrackerFrame` with Java2D `TrackPlotPanel`).
- **Packaging & Quality**: `maven-shade-plugin` (`3.6.2`), JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Internet / Hardware Notes**: `--demo`, file, TCP, and simulator run completely offline. Live physical NMEA serial GPS streaming (`SerialPositionSource`) requires hardware UART/USB GPS hardware (**`UNVERIFIED` on live hardware** in this environment; `--ports` host descriptor enumeration was verified).

---

## 5. Folder Structure
```text
10-GPS-Location-Tracker/
├── config/checkstyle.xml
├── docs/ARCHITECTURE.md
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/java/dev/javaprojects/gpstracker/
    │   ├── GeofenceMonitor.java
    │   ├── GpsException.java
    │   ├── GpsFix.java
    │   ├── GpsTrackerFrame.java
    │   ├── Main.java
    │   ├── NmeaParser.java
    │   ├── PositionSource.java
    │   ├── PositionSources.java
    │   ├── TrackAnalytics.java
    │   └── TrackExporter.java
    └── test/java/dev/javaprojects/gpstracker/
        └── GpsTrackerTest.java
```

---

## 6. Prerequisites
- **JDK 21+** (`java` and `javac`)
- Desktop display for Swing `GpsTrackerFrame` (`--demo`, `--ports`, `--parse`, and unit/TCP tests execute headlessly)
- Optional physical NMEA-0183 serial GPS receiver for hardware `SerialPositionSource` capture

---

## 7. Build and Run

### Windows (PowerShell / CMD)
```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp clean verify -Pquality
java -jar target\gps-location-tracker-1.0.0.jar
java -jar target\gps-location-tracker-1.0.0.jar --demo
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/gps-location-tracker-1.0.0.jar
java -jar target/gps-location-tracker-1.0.0.jar --demo
```

---

## 8. How to Use
- Launch Swing Track Plotter & NMEA Replay UI:
  - `java -jar target/gps-location-tracker-1.0.0.jar`
- Run automated London-Paris check, synthetic NMEA parsing, geofencing, and GPX/SVG export demo:
  - `java -jar target/gps-location-tracker-1.0.0.jar --demo`
- List detected OS serial ports (`jSerialComm`):
  - `java -jar target/gps-location-tracker-1.0.0.jar --ports`
- Parse a recorded `.nmea` log and print track analytics:
  - `java -jar target/gps-location-tracker-1.0.0.jar --parse sample.nmea`

---

## 9. Sample Output (`--demo`)
```text
LondonParisKm=343.6 Fixes=50 DistanceM=1096.8 StationarySecs=12 GeofenceEvents=2 GpxBytes=5093 SvgBytes=866
```

---

## 10. Testing Instructions
```bash
./mvnw -B -ntp clean verify -Pquality
```
`GpsTrackerTest` passes `5/5` tests (`0` failures, `0` skipped), Checkstyle passes with `0` violations, and SpotBugs reports `0` bugs. JaCoCo line coverage across core NMEA/analytics/export/network classes (`NmeaParser`, `TrackAnalytics`, `GeofenceMonitor`, `TrackExporter`, `TcpPositionSource`, `FilePositionSource`, `SimulatedPositionSource`, `GpsFix`) is `349/416` (`83.9%`), and `404/601` (`67.2%`) across all non-`Main` classes including Swing `GpsTrackerFrame` and unexecuted hardware `SerialPositionSource`. Covered scenarios include London–Paris Haversine accuracy, NMEA GGA/RMC parsing with XOR checksum rejection and `V` void filtering, 3-sample smoothed elevation vs noisy jitter, `>= 10s` stationary drift filtering, circular geofence `ENTER`/`EXIT` events, StAX GPX 1.1 + CSV + SVG export, live loopback `TcpPositionSource` socket ingestion, `FilePositionSource` replay, and Swing EDT UI disposal.

---

## 11. Hardware Limitations (`UNVERIFIED`)
- **Live Serial GPS Hardware**: No physical serial GPS receiver is attached in the verification environment, so live UART NMEA streaming through `SerialPositionSource` is **`UNVERIFIED` on physical hardware** (validated via `jSerialComm` `--ports` descriptor enumeration and `PositionSource` unit tests over `TCP` and `File` implementations).

---

## 12. Known Limitations & Engineering Decisions
- **Projection Scale**: Vector SVG and Swing `TrackPlotPanel` use equirectangular local scaling (`cos(meanLat)`) suited to regional tracks rather than global polar routes.
- **Native `jSerialComm` Access**: Java 21 prints standard native-library load notices for `jSerialComm`; launch with `--enable-native-access=ALL-UNNAMED` to silence future JDK warnings.
