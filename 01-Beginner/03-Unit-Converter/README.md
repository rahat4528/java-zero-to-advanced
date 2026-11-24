# 03-Unit-Converter

A Java 21 console unit converter supporting six measurement categories, table-driven rational conversion factors, case-insensitive aliases, 6-significant-digit formatting, and a bounded 10-entry conversion history.

---

## 1. Overview
**03-Unit-Converter** converts values across Length (`mm`, `cm`, `m`, `km`, `in`, `ft`, `yd`, `mi`), Mass (`mg`, `g`, `kg`, `oz`, `lb`), Temperature (`C`, `F`, `K`), Volume (`ml`, `l`, `tsp`, `tbsp`, `cup`, `US gal`), Speed (`m/s`, `km/h`, `mph`, `knot`), and Data Size (`B`, `KB`, `MB`, `GB`, `TB` using 1024-based powers). Linear units use exact rational factors (`BigDecimal` numerator/denominator) to a category base unit, while temperatures run through Kelvin with absolute-zero validation.

---

## 2. Problem Statement
Ad-hoc unit converters frequently mix floating-point approximation errors across chained unit hops, fail to distinguish SI decimal kilobytes (`1000`) from binary 1024-based `KB`, or silently permit physically impossible temperatures below `0 K`.

---

## 3. Objectives
- Model linear conversions via table-driven unit definitions rather than hard-coded pairwise branches.
- Support case-insensitive aliases (`"meter"`, `"meters"`, `"m"`, `"celsius"`, `"kib"`).
- Format output to 6 significant digits using `MathContext` (`RoundingMode.HALF_UP`).
- Maintain a bounded 10-entry conversion history (`ArrayDeque`).
- Reject unknown units, non-numeric values, and temperatures below absolute zero (`-273.15 °C`, `-459.67 °F`, `0 K`).

---

## 4. Features
- **Table-Driven Rational Unit Registry**: Speed ratios (`km/h = 1000/3600 m/s`, `knot = 1852/3600 m/s`) avoid repeating-decimal truncation during round-trips (`DECIMAL128`).
- **Dedicated Thermodynamic Temperature Engine**: Validates `< 0 K` bounds across `C`, `F`, and `K`.
- **1024-Based Binary Data Units**: `1 KB = 1024 B` up through `TB`.
- **Bounded History Deque**: Displays up to the 10 most recent conversions newest-first.

---

## 5. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — records (`UnitDefinition`, `ConversionRecord`) and switch expressions.
- **Core APIs**: `java.math.BigDecimal`, `java.math.MathContext`, `java.util.ArrayDeque`, `java.util.Scanner` — standard JDK only.
- **Testing & Quality**: JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google-style Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Database Required**: No.
- **Internet / External Service Required**: No.

---

## 6. Folder Structure
```text
03-Unit-Converter/
├── config/checkstyle.xml
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/java/dev/javaprojects/unitconverter/
    │   ├── ConversionRecord.java
    │   ├── Converter.java
    │   ├── History.java
    │   ├── Main.java
    │   ├── UnitCategory.java
    │   ├── UnitConversionException.java
    │   └── UnitDefinition.java
    └── test/java/dev/javaprojects/unitconverter/
        └── UnitConverterTest.java
```

---

## 7. Prerequisites
- **JDK 21+** (`java` and `javac`)
- No external libraries, databases, or network access required

---

## 8. Build and Run

### Windows (PowerShell / CMD)
```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp clean verify -Pquality
java -jar target\unit-converter-1.0.0.jar
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/unit-converter-1.0.0.jar
```

---

## 9. Testing Instructions
```bash
./mvnw -B -ntp clean verify
```
All-pairs round-trip test checks relative error `< 1e-9` across every unit pair in all 6 categories. JaCoCo coverage on non-`Main` classes: `193/202` lines (`95.5%`).

---

## 10. Demo Evidence
Captured from executing `java -jar target\unit-converter-1.0.0.jar` with scripted menu selections (`1 mi -> meters`, `0 celsius -> fahrenheit`, `-300 C -> K` rejection, history `h`, quit `q`):

```text
=== Unit Converter ===
1. Length      2. Mass        3. Temperature
4. Volume      5. Speed       6. Data Size (1024-based)
h. History (last 10)          q. Quit
Choose option: Available units: mm, cm, m, km, in, ft, yd, mi
From unit: To unit: Value: Result: [Length] 1 mi = 1609.34 m

=== Unit Converter ===
...
Choose option: Available units: C, F, K
From unit: To unit: Value: Result: [Temperature] 0 C = 32 F

=== Unit Converter ===
...
Choose option: Available units: C, F, K
From unit: To unit: Value: Conversion error: Temperature cannot be below absolute zero (0 K / -273.15 C / -459.67 F)

=== Unit Converter ===
...
Choose option: --- Last 2 Conversion(s) ---
 1. [Temperature] 0 C = 32 F
 2. [Length] 1 mi = 1609.34 m

=== Unit Converter ===
...
Choose option: Goodbye.
```

---

## 11. Known Limitations
- Displayed results round to 6 significant digits (`1 mi = 1609.34 m`), whereas `ConversionRecord.resultValue()` retains full `DECIMAL128` precision (`1609.344`).
- Data size units use binary `1024`-based factors (`KB = 1024 B`) rather than SI decimal `1000`-based prefixes.

---

## 12. Testing Status
- **Built**: Yes (`maven.compiler.release=21` compiled with `JBR-25.0.2`, `-Xlint:all -Werror`, zero warnings; Checkstyle + SpotBugs `-Pquality` passed with 0 findings).
- **Run**: Yes (interactive CLI demo covering conversions, absolute-zero rejection, and history verified).
- **Tested**: 6 / 6 JUnit 5 tests passed (0 failed, 0 skipped).
- **Unverified**: None.
