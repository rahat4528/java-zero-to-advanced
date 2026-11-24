# Project Execution & Testing Guide

Every project in this repository is **completely self-contained**. There is no root parent POM and zero cross-project code or dependency sharing.

---

## 1. Standard Build & Verification Pattern

Navigate into any project directory and use its committed Maven Wrapper:

### Linux / macOS
```bash
cd 01-Beginner/01-Grade-Calculator
./mvnw -B -ntp clean verify
```

### Windows (PowerShell / CMD)
```powershell
cd 01-Beginner\01-Grade-Calculator
.\mvnw.cmd -B -ntp clean verify
```

The `clean verify` lifecycle:
1. Compiles `src/main/java` and `src/test/java` targeting Java 21 (`--release 21`) with `-Xlint:all` and `-Werror`.
2. Runs all JUnit 5 unit and integration tests via Maven Surefire.
3. Packages a runnable JAR into `target/<artifactId>-<version>.jar` (`maven-jar-plugin` for JDK-only projects, `maven-shade-plugin` for projects with runtime dependencies).
4. Generates the JaCoCo coverage report at `target/site/jacoco/index.html`.

---

## 2. Running Static Quality Checks (`-Pquality`)

Run Checkstyle and SpotBugs via the `quality` profile:

```bash
./mvnw -B -ntp clean verify -Pquality
```

Checkstyle reads each project's local `config/checkstyle.xml`, and SpotBugs fails the build on any high-priority findings.

---

## 3. Running Packaged Applications

Execute the built JAR with Java 21+:

```bash
java -jar target/<artifact>.jar
```

For multi-entrypoint projects (such as `02-Intermediate/04-Group-Chat-App`, `03-Advanced/13-Cloud-Storage-App`, or `03-Advanced/14-Online-Banking-System`), pass the subcommand or role flag documented in that project's `README.md` (for example `server`, `client`, or `--help`).

---

## 4. Environment & Secret Configuration

Projects that optionally read API URLs, webhook secrets, or keystores ship a `.env.example` file and read configuration from environment variables (`System.getenv`). Never commit `.env` files or real credentials.

---

## 5. Cleaning Artifacts

Remove `target/` artifacts at any time:
```bash
./mvnw -B -ntp clean
```
`target/` is ignored by `.gitignore` and never committed.
