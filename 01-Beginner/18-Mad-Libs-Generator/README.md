# 18-Mad-Libs-Generator

A Java 21 console Mad Libs generator with 6 bundled original templates, indexed placeholder reuse (`{noun#1}`), escaped literal braces (`{{` / `}}`), line-numbered syntax diagnostics, and saved story exports.

---

## 1. Overview
**18-Mad-Libs-Generator** parses story templates into typed `Token` sequences (`TextToken` and `PlaceholderToken`), gathers unique user prompt slots via `PlaceholderCollector`, substitutes answers cleanly in `Renderer`, and saves generated stories under `stories/`. Bundled word lists power `--random-fill` (with optional `--seed N`) for repeatable offline demos.

---

## 2. Problem Statement
Simple `String.replace` template tools corrupt literal braces, ask twice when a slot like `{noun#1}` should reuse the same word, and crash silently or obscurely when templates contain unclosed braces. Tokenizing templates up front avoids double-substitution bugs and gives clear line-numbered errors.

---

## 3. Objectives
- Ship 6 original story templates under `src/main/resources/templates/` (loaded into `templates/` or directly from resources).
- Parse `{placeholder}`, `{placeholder#index}` reuse slots, and `{{` / `}}` literal brace escapes accurately.
- Report exact line numbers on unmatched `{` or `}` or empty `{}` placeholders.
- Provide random or manual template selection, prompt rejection of blank answers, story file export, and `--random-fill --seed N`.

---

## 4. Features
- **6 Original Templates**: `01_space_mission.txt`, `02_code_debug.txt`, `03_ocean_expedition.txt`, `04_morning_bakery.txt`, `05_time_machine.txt`, `06_mountain_camp.txt`.
- **Indexed Reuse & Brace Escaping**: `{word#1}` prompts once and substitutes every matching occurrence; `{{` and `}}` render single literal braces.
- **Line-Numbered Parse Diagnostics**: `TemplateParseException` reports 1-based line numbers for malformed braces or empty placeholders.
- **Seeded Auto-Fill Mode**: `--random-fill --seed N` chooses a template and fills prompts automatically for quick demos.

---

## 5. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — `sealed interface Token` with `TextToken` / `PlaceholderToken` and `PromptSlot` records.
- **Core APIs**: `java.nio.file.Files`, `java.time.Instant`, `java.util.Random`, `java.util.Scanner` — standard JDK only.
- **Testing & Quality**: JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google-style Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Database Required**: No (text templates and saved `.txt` stories).
- **Internet / External Service Required**: No.

---

## 6. Folder Structure
```text
18-Mad-Libs-Generator/
├── config/checkstyle.xml
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/
    │   ├── java/dev/javaprojects/madlibs/
    │   │   ├── Main.java
    │   │   ├── PlaceholderCollector.java
    │   │   ├── Renderer.java
    │   │   ├── Template.java
    │   │   ├── TemplateParseException.java
    │   │   ├── TemplateRepository.java
    │   │   └── Token.java
    │   └── resources/templates/
    │       ├── 01_space_mission.txt
    │       ├── 02_code_debug.txt
    │       ├── 03_ocean_expedition.txt
    │       ├── 04_morning_bakery.txt
    │       ├── 05_time_machine.txt
    │       └── 06_mountain_camp.txt
    └── test/java/dev/javaprojects/madlibs/
        └── MadLibsTest.java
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
java -jar target\mad-libs-generator-1.0.0.jar
java -jar target\mad-libs-generator-1.0.0.jar --random-fill --seed 7
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/mad-libs-generator-1.0.0.jar
java -jar target/mad-libs-generator-1.0.0.jar --random-fill --seed 7
```

---

## 9. Testing Instructions
```bash
./mvnw -B -ntp clean verify -Pquality
```
JaCoCo line coverage across all non-`Main` classes: `154/171` lines (`90.1%`).

---

## 10. Demo Evidence
Captured from executing `java -jar target\mad-libs-generator-1.0.0.jar --random-fill --seed 7`:

```text
=== Mad Libs Generator ===
Available templates:
  1. 01_space_mission.txt
  2. 02_code_debug.txt
  3. 03_ocean_expedition.txt
  4. 04_morning_bakery.txt
  5. 05_time_machine.txt
  6. 06_mountain_camp.txt
  r. Random template

Selected template: 05_time_machine.txt

--- Your Story ---
Time Machine Calibration
Professor keyboard tuned the turbocharged dial to 7 megawatts and whistled the lever.
The lab arrived in the library, surrounded by pancakes humming swiftly.
Note on the brass plaque: "{Do not feed the chronometer a keyboard}".

Saved story to: ...stories\05_time_machine_txt_20261125_183318.txt
```

---

## 11. Known Limitations
- `--random-fill` writes the generated story immediately to `--stories <dir>` (defaulting to `stories/`), while interactive runs prompt for answers on stdin.
- Built-in `--random-fill` word banks use small fixed sample vocabularies for demos.

---

## 12. Testing Status
- **Built**: Yes (`maven.compiler.release=21` compiled with `JBR-25.0.2`, `-Xlint:all -Werror`, zero warnings; Checkstyle + SpotBugs `-Pquality` passed with 0 findings).
- **Run**: Yes (seeded `--random-fill --seed 7` template selection, indexed placeholder reuse, literal brace unescaping, and story export verified).
- **Tested**: 3 / 3 JUnit 5 tests passed (0 failed, 0 skipped).
- **Unverified**: None.
