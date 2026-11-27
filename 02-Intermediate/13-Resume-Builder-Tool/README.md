# 13-Resume-Builder-Tool

A Java 21 interactive CLI resume wizard and multi-format generator featuring Jackson JSON profile persistence, rule validation (dates, bullet lengths, emails, missing sections), a lightweight loop/conditional template engine with HTML escaping, and Markdown, plain-text, and 3 self-contained HTML output templates (`classic`, `modern`, `compact`).

---

## 1. Overview
**13-Resume-Builder-Tool** gathers structured candidate data via `Wizard` (or loads saved JSON profiles via `ProfileStore`), checks completeness and chronological consistency in `Validator`, and renders clean outputs across `MarkdownRenderer`, `TextRenderer`, and `HtmlRenderer` backed by a custom `TemplateEngine`.

---

## 2. Problem Statement
Ad-hoc resume generators frequently hardcode formatting logic per output type, leak unescaped `<script>` or raw HTML snippets into HTML resumes, crash when optional sections like projects or languages are empty, or fail silently on reversed date ranges.

---

## 3. Objectives
- Collect personal info, summary, work experience, education, skills, projects, and spoken languages cleanly into immutable `ResumeProfile` records saved/loaded via Jackson JSON.
- Enforce quality checks (`Validator`: missing required sections, end-before-start date ordering, `> 200`-char bullets, invalid/missing email).
- Support `{{var}}`, `{{#if ...}}`, and nested `{{#each ...}}` blocks inside `TemplateEngine` with strict HTML escaping across all 3 HTML themes (`classic`, `modern`, `compact`).
- Remain 100% standalone with zero shared code across projects.

---

## 4. Features
- **Interactive CLI Wizard (`Wizard`) & Headless `--render`**: Build new JSON profiles interactively or render existing JSON profiles cleanly from the command line.
- **3 Distinct HTML Themes + Markdown + Plain Text**: Self-contained CSS HTML layouts (`classic`, `modern`, `compact`) alongside GitHub-flavored Markdown and plain text.
- **XSS-Safe Rendering & Clean Optional Sections**: Escapes `& < > " '` cleanly in HTML outputs and omits empty headings (`Summary`, `Projects`, `Languages`) automatically.
- **UTF-8 & Chronological Validation**: Handles non-ASCII names/cities (`José García`, `München`, `東京`) and flags reversed dates or verbose bullet points.

---

## 5. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — immutable nested records (`ResumeProfile`, `PersonalInfo`, `ExperienceItem`, `EducationItem`, `ProjectItem`, `LanguageItem`), switch expressions, text blocks.
- **JSON Serialization**: Jackson (`com.fasterxml.jackson.databind:jackson-databind:2.23.0`) — required by spec for profile serialization/deserialization.
- **Packaging & Quality**: `maven-shade-plugin` (`3.6.2`), JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Internet / External Service Required**: No.

---

## 6. Folder Structure
```text
13-Resume-Builder-Tool/
├── config/checkstyle.xml
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/
    │   ├── java/dev/javaprojects/resumebuilder/
    │   │   ├── HtmlRenderer.java
    │   │   ├── Main.java
    │   │   ├── MarkdownRenderer.java
    │   │   ├── ProfileStore.java
    │   │   ├── Renderer.java
    │   │   ├── ResumeContext.java
    │   │   ├── ResumeException.java
    │   │   ├── ResumeProfile.java
    │   │   ├── TemplateEngine.java
    │   │   ├── TextRenderer.java
    │   │   ├── Validator.java
    │   │   └── Wizard.java
    │   └── resources/templates/
    │       ├── classic.html
    │       ├── compact.html
    │       └── modern.html
    └── test/java/dev/javaprojects/resumebuilder/
        └── ResumeBuilderTest.java
```

---

## 7. Prerequisites
- **JDK 21+** (`java` and `javac`)
- No database or external internet access required

---

## 8. Build and Run

### Windows (PowerShell / CMD)
```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp clean verify -Pquality
java -jar target\resume-builder-tool-1.0.0.jar --demo
java -jar target\resume-builder-tool-1.0.0.jar --wizard --save-json my_resume.json --format html --template modern -o resume.html
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/resume-builder-tool-1.0.0.jar --demo
java -jar target/resume-builder-tool-1.0.0.jar --wizard --save-json my_resume.json --format html --template modern -o resume.html
```

---

## 9. Testing Instructions
```bash
./mvnw -B -ntp clean verify -Pquality
```
JaCoCo line coverage across core model, template, validation, rendering, and JSON store classes (`Wizard` and `Main` excluded) is `257/326` lines (`78.8%`; `257/389`, `66.1%` across all non-`Main` classes). Tests verify exact golden renders for Markdown/text/all-3-HTML templates, XSS `<script>` escaping, JSON round trips, validation checks (missing sections, >200 char bullets, reversed dates, missing email), omitted optional headings, and non-ASCII UTF-8 text.

---

## 10. Demo Evidence
Captured from real invocations of `target\resume-builder-tool-1.0.0.jar`:

```text
> java -jar target\resume-builder-tool-1.0.0.jar --demo
Validation warnings: 0
--- MARKDOWN DEMO ---
# Elena Vance
*Senior Systems Engineer*
elena.vance@example.invalid | +1-555-0148 | Austin, TX | https://example.invalid/elena

## Summary
Backend engineer focused on JVM reliability and storage tooling.

## Experience
### Staff Java Engineer - Northstar Data (2022-03 - Present)
- Reduced tail ingestion latency by 38% across batch workers.
- Migrated billing pipelines to integer minor units cleanly.
...
--- CLASSIC HTML EXCERPT ---
HTML length=2231 chars (contains header=true)

> java -jar target\resume-builder-tool-1.0.0.jar --render does_not_exist.json
Resume error: Profile JSON file does not exist: does_not_exist.json
(Exit code: 1)
```

---

## 11. Known Limitations
- Date ordering validation recognizes `YYYY`, `YYYY-MM`, `YYYY-MM-DD`, `"Present"`, and English `"Month YYYY"` strings; arbitrary free-form date strings skip chronological comparison without error.
- Template loops iterate flat property maps prepared in `ResumeContext`; custom user templates must use supported context field names.

---

## 12. Testing Status
- **Built**: Yes (`maven.compiler.release=21` compiled with `JBR-25.0.2`, `-Xlint:all -Werror`, zero warnings; Checkstyle + SpotBugs `-Pquality` passed with 0 findings).
- **Run**: Yes (`--demo` rendering Markdown + Classic HTML with zero validation warnings, and `--render` missing-file error exit `1`).
- **Tested**: 2 / 2 JUnit 5 test suites passed (0 failed, 0 skipped).
- **Unverified**: Manual interactive TTY keyboard input through `Wizard` (renderers, validation, JSON store, and templates all tested end-to-end).
