# 07-Java-Compiler-UI

A Java 21 interactive Java IDE compiler and runner built directly on `javax.tools.JavaCompiler` (`ToolProvider.getSystemJavaCompiler()`), JDK Compiler Tree AST parsing (`JavacTask.parse()`), a CLI `javac` fallback diagnostic parser, `ProcessBuilder` / `ProcessHandle` tree termination, a hand-written Java 21 lexical analyzer, and a Swing editor with line-number diagnostic gutters and double-click navigation.

---

## 1. Overview & Architecture
**07-Java-Compiler-UI** keeps compilation, AST `main`-class detection, CLI output parsing, lexing, and process tree control cleanly separated from Swing (`CompilerFrame`). See [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) for pipeline diagrams, threading details, and security considerations.

---

## 2. Problem Statement
Educational Java compilers often break on paths containing spaces or Windows drive letters, block the Swing EDT while compiling or executing user code, leave orphaned infinite-loop child processes running after cancellation, or fail silently when `ToolProvider.getSystemJavaCompiler()` is unavailable on a JRE.

---

## 3. Objectives
- Support selectable compiler/runtime flag presets (`--release 17`, `--release 21`, `-Xlint:all`, `-g`, `--enable-preview`).
- Discover candidate `main` entry classes cleanly via `JavacTask.parse()` AST scanning without running code generation.
- Parse both programmatic `DiagnosticCollector` messages and CLI `javac` stderr diagnostics (paths with spaces, Windows drive prefixes, columns, warnings, notes).
- Run compiled classes in isolated JVM processes streaming UTF-8 `stdout` (green) and `stderr` (red), accepting interactive `stdin`, and force-killing the process tree (`ProcessHandle.descendants()`) on configurable timeout (`10s` default).
- Provide a hand-written Java 21 lexer token inspector supporting multi-line text blocks (`"""..."""`), JLS `\uXXXX` unicode escapes, and `//` inside string literals.

---

## 4. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — `javax.tools.JavaCompiler`, `com.sun.source.util.JavacTask`, `ProcessHandle`, records, switch expressions, text blocks.
- **UI**: Swing (`CompilerFrame`, custom Java2D `LineMarkerGutter`, styled `JTextPane`, diagnostics & token `JTable`s).
- **Packaging & Quality**: `maven-jar-plugin` (`3.5.1`, runnable single JAR — zero runtime dependencies), JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Internet / External Service Required**: No.

---

## 5. Folder Structure
```text
07-Java-Compiler-UI/
├── config/checkstyle.xml
├── docs/ARCHITECTURE.md
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/java/dev/javaprojects/compilerui/
    │   ├── CompileFlagPreset.java
    │   ├── CompilerException.java
    │   ├── CompilerFrame.java
    │   ├── CompilerService.java
    │   ├── DiagnosticItem.java
    │   ├── JavaLexer.java
    │   ├── JavacOutputParser.java
    │   ├── Main.java
    │   ├── MainClassFinder.java
    │   └── ProcessRunner.java
    └── test/java/dev/javaprojects/compilerui/
        └── JavaCompilerUiTest.java
```

---

## 6. Prerequisites
- **JDK 21+** required (`javac` / `jdk.compiler` module must be present; JRE-only runtimes lack `ToolProvider.getSystemJavaCompiler()`)
- Desktop display for Swing `CompilerFrame` (`--demo`, `--compile`, `--lex`, and core tests run headlessly)

---

## 7. Build and Run

### Windows (PowerShell / CMD)
```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp clean verify -Pquality
java -jar target\java-compiler-ui-1.0.0.jar
java -jar target\java-compiler-ui-1.0.0.jar --demo
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/java-compiler-ui-1.0.0.jar
java -jar target/java-compiler-ui-1.0.0.jar --demo
```

---

## 8. How to Use
- Launch the Swing Compiler UI (optionally passing an initial `.java` file):
  - `java -jar target/java-compiler-ui-1.0.0.jar [file.java]`
- Compile a file from CLI with structured diagnostics:
  - `java -jar target/java-compiler-ui-1.0.0.jar --compile path/to/App.java`
- Inspect lexical tokens produced by `JavaLexer`:
  - `java -jar target/java-compiler-ui-1.0.0.jar --lex path/to/App.java`
- Run the automated verification demo (compiles under paths containing spaces, executes main class, triggers structured diagnostics on broken code, kills infinite loop after timeout):
  - `java -jar target/java-compiler-ui-1.0.0.jar --demo`

---

## 9. Sample Output (`--demo`)
```text
MainFound=demo.app.Greeter SpacedCompileSuccess=true RunExit=0 DiagnosticsOnBroken=1 LoopCompiled=true TimeoutKilled=true
```

---

## 10. Testing Instructions
```bash
./mvnw -B -ntp clean verify -Pquality
```
`JavaCompilerUiTest` passes `7/7` tests (`0` failures, `0` skipped), Checkstyle passes with `0` violations, and SpotBugs reports `0` findings. JaCoCo line coverage across core logic classes (`MainClassFinder`, `JavaLexer`, `JavacOutputParser`, `CompileFlagPreset`, `CompilerService`, `ProcessRunner`, `DiagnosticItem`) is `452/559` (`80.9%`), and `584/854` (`68.4%`) across all non-`Main` classes including Swing `CompilerFrame`. Verified scenarios include deliberate compile diagnostics, Windows/Unix spaces-in-path `javac` CLI parser fixtures, compiling & running files under spaced folders with piped UTF-8 stdin, Java 21 text blocks + `\uXXXX` unicode escapes + `//` inside strings, 450 ms infinite-loop process-tree termination, empty main-class handling, external `javac` CLI fallback compilation, and EDT Swing `CompilerFrame` disposal.

---

## 11. Security & Sandboxing Warning
> [!WARNING]
> Compiled Java snippets run as local JVM child processes under the current user's OS privileges without sandboxing. Never compile or run untrusted Java code inside this application.

---

## 12. Known Limitations & Engineering Decisions
- **JDK Requirement**: Programmatic compilation via `ToolProvider.getSystemJavaCompiler()` and `JavacTask.parse()` requires a JDK 21+ installation (`jdk.compiler`); when unavailable or explicitly requested, `CompilerService.compileWithCliJavac` invokes an external `javac` executable and parses diagnostics with `JavacOutputParser`.
- **Single-Workspace Classpath**: Compilation targets single files or local workspace folders without pulling external Maven dependencies dynamically.
