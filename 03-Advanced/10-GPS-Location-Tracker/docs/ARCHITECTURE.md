# Architecture — 10-GPS-Location-Tracker

## 1. Overview & Goals
**10-GPS-Location-Tracker** ingests live or recorded NMEA 0183 (`GGA` + `RMC`) telemetry streams behind a clean `PositionSource` abstraction (`Serial`, `TCP`, `File`, `Simulator`), computes accurate Haversine distances, applies smoothed elevation gain and stationary-drift filtering, fires circular geofence transition alerts, exports valid GPX 1.1 (`XMLStreamWriter`), CSV, and equirectangular SVG plots, and renders live `1x`/`10x` playback in Swing.

---

## 2. Core Components

| Class | Responsibility |
| --- | --- |
| `GpsException` | Unchecked domain exception covering malformed NMEA, I/O, and hardware port failures. |
| `PositionSource` | Interface implemented cleanly by `SerialPositionSource` (`jSerialComm`), `TcpPositionSource`, `FilePositionSource`, and `SimulatedPositionSource`. |
| `NmeaParser` | Validates `$...*XX` XOR checksums and converts `GGA` / `RMC` sentences (`ddmm.mmmm` DM to decimal degrees) into `NmeaSentence` / merged `GpsFix` records. |
| `TrackAnalytics` | WGS-84 Haversine distance, 3-point smoothed + hysteresis elevation gain, and stationary period detector (`< 0.5 m/s` sustained `>= 10s`). |
| `GeofenceMonitor` | Stateful circular geofence evaluator emitting `ENTER` / `EXIT` events cleanly on boundary crossings. |
| `TrackExporter` | Writes GPX 1.1 via `XMLStreamWriter`, UTF-8 CSV, and cosine-corrected SVG track + geofence overlays. |
| `GpsTrackerFrame` | Swing map plot (`TrackPlotPanel`), live fix dashboard, `1x`/`10x` NMEA replay controller, and export menu. |

---

## 3. Data Flow
```text
PositionSource (Serial / TCP / File / Simulator)
      │
      ▼  raw NMEA-0183 lines ($GPGGA / $GPRMC)
NmeaParser (XOR checksum verify -> DM-to-DD conversion -> Fix merger)
      │
      ├─▶ GeofenceMonitor (Haversine distance vs radius -> ENTER/EXIT events)
      ├─▶ TrackAnalytics (Distance, smoothed climb, stationary drift filter)
      ├─▶ TrackExporter (GPX 1.1 via XMLStreamWriter / CSV / SVG plot)
      └─▶ Swing TrackPlotPanel + Telemetry Table (off-EDT worker -> invokeLater)
```

---

## 4. Threading & Hardware Abstraction
- Telemetry ingestion and `1x` / `10x` replay execute on a cancellable daemon worker thread; all Swing state updates marshal to the EDT (`SwingUtilities.invokeLater`).
- `SerialPositionSource` integrates `com.fazecast:jSerialComm` behind `PositionSource` so full parsing, geofencing, replay, and UI behavior remain 100% testable without physical USB/UART GPS hardware.

---

## 5. Error Strategy & Known Limitations
- Corrupt checksums, `V` (void) RMC statuses, or uninitialized GGA fix quality `0` are discarded gracefully rather than polluting distance metrics or crashing the reader loop.
- Physical `jSerialComm` serial port hardware I/O cannot run in headless/no-GPS-dongle environments and is verified only up to port enumeration / interface boundaries (`UNVERIFIED` on live hardware).
- Equirectangular local SVG/Swing projection (`scaleX = cos(meanLat)`) works accurately for city/regional tracks rather than trans-polar trajectories.
