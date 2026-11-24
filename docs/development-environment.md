# Development Environment Guide

This guide describes recommended IDEs, Checkstyle/SpotBugs integration, and debugging workflows for working on any of the 60 standalone projects in this repository.

---

## 1. Recommended Editors & IDEs

Each project folder (`01-Beginner/01-Grade-Calculator`, etc.) is an independent Maven project containing its own `pom.xml`. Open **individual project directories** rather than treating the repository root as a single Maven reactor.

### A. IntelliJ IDEA
1. Choose **File → Open...** and select the specific project directory's `pom.xml` (e.g. `01-Beginner/01-Grade-Calculator/pom.xml`).
2. Under **Project Structure → SDK**, select a **JDK 21 LTS** (or newer JDK targeting language level 21).
3. Use the Maven tool window to run `verify` or invoke the `-Pquality` profile.

### B. Visual Studio Code
Recommended extensions:
- **Extension Pack for Java** (`vscjava.vscode-java-pack`)
- **Checkstyle for Java** (`shengchen.vscode-checkstyle`)

Configure `.vscode/settings.json` locally when opening an individual project:
```json
{
  "java.configuration.runtimes": [
    {
      "name": "JavaSE-21",
      "path": "C:/Program Files/Eclipse Adoptium/jdk-21",
      "default": true
    }
  ],
  "java.compile.nullAnalysis.mode": "automatic"
}
```

---

## 2. Static Quality & Coverage Tooling

Projects include:
- **`-Xlint:all` (`-Werror`)**: Enforced by default during every Maven compile.
- **JaCoCo**: Generates `target/site/jacoco/index.html` during `verify` (aiming for 70%+ coverage on logic packages).
- **Checkstyle & SpotBugs (`-Pquality`)**: Run `./mvnw -B -ntp clean verify -Pquality` using the project-local `config/checkstyle.xml` (Google-style baseline) and high-threshold SpotBugs checks.

---

## 3. Debugging & Display Notes

- **Swing GUI Projects**: Can be launched directly from `target/*.jar`. Automated UI smoke tests guard frame instantiation with `Assumptions.assumeFalse(GraphicsEnvironment.isHeadless())`. On headless Linux CI, wrap commands with `xvfb-run -a ./mvnw -B -ntp clean verify`.
- **Console / Network Apps**: Start servers (`04-Group-Chat-App`, `11-LAN-Tic-Tac-Toe`, `13-Cloud-Storage-App`, `14-Online-Banking-System`) in one terminal and clients in another, or inspect test logs under `target/surefire-reports/`.
