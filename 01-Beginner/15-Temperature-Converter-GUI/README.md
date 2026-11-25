# 15-Temperature-Converter-GUI

A Java 21 Swing desktop converter synchronizing live edits across Celsius (`°C`), Fahrenheit (`°F`), Kelvin (`K`), and Rankine (`°R`) with feedback-loop guards, configurable decimal precision, presets, and absolute-zero validation.

---

## 1. Overview
**15-Temperature-Converter-GUI** keeps all thermodynamic math in `TemperatureConverter` (converting through Kelvin with absolute-zero checks) and syncs edits across four scale text fields inside `ConverterFrame` while guarding programmatic updates against recursive `DocumentListener` events.

---

## 2. Problem Statement
Synchronizing multiple linked input fields in a GUI naively causes infinite event recursion or overwrites the user's cursor, while unguarded conversions allow unphysical temperatures below `0 K` (`-273.15 °C`). Separating conversion logic from Swing event handling keeps math pure and prevents feedback loops.

---

## 3. Objectives
- Convert accurately across Celsius, Fahrenheit, Kelvin, and Rankine via a single `TemperatureReading` snapshot.
- Reject values below absolute zero (`< 0 K`) and non-finite inputs with clear feedback.
- Provide decimal precision (`0–6`), presets, swap/clear controls, and system clipboard copy.
- Validate interactive UI text synchronization on the EDT without requiring headless skips on desktop systems.

---

## 4. Features
- **4 Synchronized Scales**: `°C`, `°F`, `K`, and `°R` fields update each other live without event feedback loops.
- **Absolute-Zero Guard**: Displays an error status when an input falls below `0 K` (`-273.15 °C`, `-459.67 °F`, `0 °R`).
- **Precision Spinner (`0–6`) & Utilities**: Adjustable decimal formatting (`HALF_UP`), quick presets (freezing, boiling, body temperature), clear, swap, and clipboard copy.
- **Headless CLI Snapshot Flag**: `--snapshot` prints `37.00 °C` formatted across all 4 scales.

---

## 5. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — `Scale` enum and `TemperatureReading` record.
- **Core APIs**: `javax.swing` (`JFrame`, `DocumentListener`, `SwingUtilities`), `java.math.BigDecimal`, `java.awt.GraphicsEnvironment` — standard JDK only.
- **Testing & Quality**: JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google-style Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Database Required**: No.
- **Internet / External Service Required**: No.

---

## 6. Folder Structure
```text
15-Temperature-Converter-GUI/
├── config/checkstyle.xml
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/java/dev/javaprojects/tempconverter/
    │   ├── ConverterFrame.java
    │   ├── Main.java
    │   └── TemperatureConverter.java
    └── test/java/dev/javaprojects/tempconverter/
        └── TemperatureConverterTest.java
```

---

## 7. Prerequisites
- **JDK 21+** (`java` and `javac`)
- Desktop display session for GUI mode (`--snapshot` works without a window)
- No database or external network required

---

## 8. Build and Run

### Windows (PowerShell / CMD)
```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp clean verify -Pquality
java -jar target\temperature-converter-gui-1.0.0.jar
java -jar target\temperature-converter-gui-1.0.0.jar --snapshot
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/temperature-converter-gui-1.0.0.jar
java -jar target/temperature-converter-gui-1.0.0.jar --snapshot
```

---

## 9. Testing Instructions
```bash
./mvnw -B -ntp clean verify -Pquality
```
JaCoCo line coverage: `37/40` lines (`92.5%`) across `TemperatureConverter`, `Scale`, and `TemperatureReading`; `139/188` lines (`73.9%`) across all non-`Main` classes including Swing UI listeners.

---

## 10. Demo Evidence
Captured from running `java -jar target\temperature-converter-gui-1.0.0.jar --snapshot`:

```text
37.00 °C = 98.60 °F = 310.15 K = 558.27 °R
```

---

## 11. Known Limitations
- Output formatting uses `HALF_UP` `BigDecimal` rounding up to 6 decimals; sub-`1e-12` negative zero artifacts are snapped to `0.0`.
- System clipboard copy and interactive button layout were not clicked manually in a desktop session, though live EDT text-field synchronization passed in `TemperatureConverterTest`.

---

## 12. Testing Status
- **Built**: Yes (`maven.compiler.release=21` compiled with `JBR-25.0.2`, `-Xlint:all -Werror`, zero warnings; Checkstyle + SpotBugs `-Pquality` passed with 0 findings).
- **Run**: Yes (`--snapshot` CLI check verified; EDT Swing `ConverterFrame` test ran on non-headless Windows display).
- **Tested**: 4 / 4 JUnit 5 tests passed (0 failed, 0 skipped).
- **Unverified**: Manual interactive clicks on preset/swap/copy-to-clipboard buttons inside a visible desktop window.
