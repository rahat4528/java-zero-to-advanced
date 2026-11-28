# Architecture — 07-Java-Compiler-UI

## 1. Overview & Goals
**07-Java-Compiler-UI** is a Java 21 interactive Java compiler, runner, diagnostics navigator, and lexical inspector built directly on `javax.tools.JavaCompiler` (`ToolProvider.getSystemJavaCompiler()`), the JDK Compiler Tree API (`JavacTask.parse()`), `ProcessBuilder` / `ProcessHandle`, a CLI `javac` diagnostic parser fallback, a hand-written Java 21 lexer, and Swing.

---

## 2. Core Components

| Class | Package | Responsibility |
| --- | --- | --- |
| `CompileFlagPreset` | `dev.javaprojects.compilerui` | Builds compiler/runtime options (`--release 17/21`, `-Xlint:all`, `-g`, `--enable-preview`). |
| `DiagnosticItem` | `dev.javaprojects.compilerui` | Immutable record capturing severity, source `Path`, 1-based line/column, code, and message. |
| `JavacOutputParser` | `dev.javaprojects.compilerui` | Stateful/regex parser turning CLI `javac` output into `DiagnosticItem` records (handles Windows drive prefixes and paths containing spaces). |
| `JavaLexer` | `dev.javaprojects.compilerui` | Hand-written Java 21 tokenizer supporting text blocks (`"""..."""`), `\uXXXX` unicode escapes, `//` inside string literals, comments, numbers, and keywords. |
| `MainClassFinder` | `dev.javaprojects.compilerui` | Parses ASTs with `JavacTask.parse()` to find candidate `main` entry classes without executing bytecode generation. |
| `CompilerService` | `dev.javaprojects.compilerui` | Compiles sources via programmatic `JavaCompiler` (`StandardJavaFileManager` + `DiagnosticCollector`) or CLI `javac` fallback. |
| `ProcessRunner` | `dev.javaprojects.compilerui` | Launches target JVMs cleanly, streams UTF-8 `stdout`/`stderr`, relays interactive `stdin`, and kills stuck process trees (`ProcessHandle.descendants()`) after configurable timeout (default `10s`). |
| `CompilerFrame` | `dev.javaprojects.compilerui` | Swing UI featuring custom diagnostic line-number gutter, double-click jump diagnostics table, token viewer tab, and color-styled console. |

---

## 3. Data Flow
```text
Editor Buffer ──▶ Save to UTF-8 workspace file (supports paths with spaces)
      │
      ├─▶ JavaLexer.tokenize() ───────────────▶ Token Inspector Table
      ├─▶ MainClassFinder.findMainClasses() ──▶ Candidate Main Class Dropdown
      └─▶ CompilerService.compile()
             │  (JavaCompiler + DiagnosticCollector OR CLI javac fallback)
             ├─▶ Errors/Warnings ──▶ Gutter Markers + Double-Click Diagnostics Table
             └─▶ Success ──────────▶ ProcessRunner (java -cp <out> <Main>)
                                        ├── stdout/stderr reader threads ──▶ Colored Console
                                        └── Timeout watchdog ──▶ Kill descendants + root
```

---

## 4. Threading Model
- Swing event listeners trigger compilation and child process launches off the EDT via single-thread/background executors (`SwingUtilities.invokeLater` marshals UI updates back to EDT).
- `ProcessRunner` uses two dedicated UTF-8 stream-gobbler threads (`stdout`, `stderr`) and a scheduled watchdog (`ScheduledExecutorService`) that force-terminates descendants first (`ProcessHandle.descendants().forEach(ProcessHandle::destroyForcibly)`) if a user program hangs.

---

## 5. Error Strategy & Security Notes
- **JDK vs JRE Detection**: If `ToolProvider.getSystemJavaCompiler()` returns `null` (running under a JRE without `jdk.compiler`), `CompilerService` throws a clear `CompilerException` instructing the user to use JDK 21+ or configure the CLI `javac` path.
- **Security Notice**: Compiled user programs execute as local JVM child processes under the current OS user's permissions with no JVM/OS sandbox (`SecurityManager` was deprecated/removed in modern Java). Do not compile and run untrusted Java code in this tool.

---

## 6. Known Limitations
- Automatic classpath resolution is designed for single-project workspace folders and JDK standard modules rather than multi-module Maven dependency resolution.
- `javac` process timeout kills the immediate JVM process tree (`10s` default); detached system daemons spawned via OS wrappers may survive if detached from session ancestry.
