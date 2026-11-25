# 16-BMI-Calculator

A Java 21 console Body Mass Index calculator supporting Metric (`kg`, `cm`) and Imperial (`lb`, `ft + in`) units, WHO classifications, healthy weight ranges, adult-only age notices, and CSV history logging.

---

## 1. Overview
**16-BMI-Calculator** implements pure BMI calculation, imperial-to-metric conversion, range validation (`20–500 kg`, `100–250 cm`), WHO classification thresholds, healthy weight range calculation, and `age < 18` advisories inside `BmiCalculator`, while `BmiHistoryStore` appends timestamped measurements to CSV using an injected `Clock`.

---

## 2. Problem Statement
Inline BMI scripts often lack input bounds checks, silently misclassify minors under WHO adult cutoff tables, or omit the context of healthy weight ranges and medical screening disclaimers. Separating calculation and CSV persistence yields clear, testable logic.

---

## 3. Objectives
- Support both Metric (`kg`, `cm`) and Imperial (`lb`, `ft + in`) workflows with exact conversion constants (`0.45359237 kg/lb`, `2.54 cm/in`).
- Enforce physical range bounds (`20–500 kg`, `100–250 cm`) and reject non-finite or out-of-range inputs cleanly.
- Map 1-decimal rounded BMI across all 8 WHO categories and compute the healthy `18.5–24.9` weight range for the user's height.
- Highlight the `screening tool, not medical advice` disclaimer and note when adult tables do not apply (`< 18` years).

---

## 4. Features
- **Metric & Imperial Calculators**: Rounds weights, heights, healthy range endpoints, and BMI cleanly to 1 decimal (`HALF_UP`).
- **WHO Category Lookup**: Severe thinness (`< 16`), Moderate thinness (`16–16.9`), Mild thinness (`17–18.4`), Normal (`18.5–24.9`), Overweight (`25–29.9`), Obese I (`30–34.9`), Obese II (`35–39.9`), and Obese III (`>= 40`).
- **Age & Disclaimer Guards**: Displays `"BMI is a screening tool, not medical advice."` on launch and every report; flags ages under 18 cleanly.
- **CSV History Log**: Saves measurements to `bmi_history.csv` (or custom path via `--history <path>`) and views stored entries.

---

## 5. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — `BmiResult` record.
- **Core APIs**: `java.math.BigDecimal`, `java.nio.file.Files`, `java.time.Clock`, `java.util.Scanner` — standard JDK only.
- **Testing & Quality**: JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google-style Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Database Required**: No (local `bmi_history.csv`).
- **Internet / External Service Required**: No.

---

## 6. Folder Structure
```text
16-BMI-Calculator/
├── config/checkstyle.xml
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/java/dev/javaprojects/bmicalc/
    │   ├── BmiCalculator.java
    │   ├── BmiHistoryStore.java
    │   ├── BmiValidationException.java
    │   └── Main.java
    └── test/java/dev/javaprojects/bmicalc/
        └── BmiCalculatorTest.java
```

---

## 7. Prerequisites
- **JDK 21+** (`java` and `javac`)
- No database or external network required

---

## 8. Build and Run

### Windows (PowerShell / CMD)
```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp clean verify -Pquality
java -jar target\bmi-calculator-1.0.0.jar
java -jar target\bmi-calculator-1.0.0.jar --history my_bmi.csv
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/bmi-calculator-1.0.0.jar
java -jar target/bmi-calculator-1.0.0.jar --history my_bmi.csv
```

---

## 9. Testing Instructions
```bash
./mvnw -B -ntp clean verify -Pquality
```
JaCoCo line coverage across all non-`Main` classes: `85/90` lines (`94.4%`).

---

## 10. Demo Evidence
Captured from executing `java -jar target\bmi-calculator-1.0.0.jar` with Metric (`25 yrs, 70 kg, 175 cm`), Imperial (`16 yrs, 150 lb, 5 ft 6 in`), and History view:

```text
=== BMI Calculator ===
BMI is a screening tool, not medical advice.

1. Metric (kg, cm)   2. Imperial (lb, ft + in)   3. View History   4. Exit
Choose option: Age (years): Weight (20-500 kg): Height (100-250 cm):
Weight   : 70.0 kg
Height   : 175.0 cm
Age      : 25
BMI      : 22.9
Category : Normal
Healthy weight range for height: 56.7 - 76.3 kg
Notice   : BMI is a screening tool, not medical advice.

1. Metric (kg, cm)   2. Imperial (lb, ft + in)   3. View History   4. Exit
Choose option: Age (years): Weight (lb): Height (feet): Height (inches):
Weight   : 68.0 kg
Height   : 167.6 cm
Age      : 16
BMI      : 24.2
Category : N/A (adult category reference: Normal)
Note: Individuals under 18 should not use WHO adult BMI categories.
Healthy weight range for height: 52.0 - 70.0 kg
Notice   : BMI is a screening tool, not medical advice.

1. Metric (kg, cm)   2. Imperial (lb, ft + in)   3. View History   4. Exit
Choose option: timestamp,age,weight_kg,height_cm,bmi,category
2026-11-25T18:33:17.875225Z,25,70.0,175.0,22.9,Normal
2026-11-25T18:33:17.879967600Z,16,68.0,167.6,24.2,Under-18 (adult tables inapplicable)

1. Metric (kg, cm)   2. Imperial (lb, ft + in)   3. View History   4. Exit
Choose option: Goodbye.
```

---

## 11. Known Limitations
- BMI classifies weight-to-height ratio only and does not distinguish muscle mass from body fat or apply pediatric growth percentiles for ages under 18.
- History CSV uses plain unquoted numeric fields and expects valid decimal/integer inputs per line.

---

## 12. Testing Status
- **Built**: Yes (`maven.compiler.release=21` compiled with `JBR-25.0.2`, `-Xlint:all -Werror`, zero warnings; Checkstyle + SpotBugs `-Pquality` passed with 0 findings).
- **Run**: Yes (metric, imperial, underage advisory, and CSV history replay verified via runnable JAR).
- **Tested**: 4 / 4 JUnit 5 tests passed (0 failed, 0 skipped).
- **Unverified**: None.
