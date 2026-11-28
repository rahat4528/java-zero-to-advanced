# 06-Custom-IDE-Plugin

A multi-module Java 21 plugin-extensible text editor host (`plugin-api`, `host`, `plugins/word-count`, `plugins/todo-finder`, `plugins/trim-whitespace`) loading external `plugins/*.jar` bundles via isolated `URLClassLoader` instances, `plugin.json` manifest validation, `ServiceLoader<EditorPlugin>` discovery, boundary-guarded command/event dispatch, and clean unload/reload lifecycle management.

---

## 1. Overview & Architecture
**06-Custom-IDE-Plugin** strictly separates a zero-Swing `plugin-api` contract from the Swing host and from each plugin module. External JARs are validated via `PluginManifest`, isolated beneath a filtering parent classloader (`PluginClassLoader` blocking access to `dev.javaprojects.ideplugin.host.*`), wired to `HostApiImpl`, registered in `CommandRegistry`, and cleanly torn down via `PluginManager.unloadAll()`. See [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) for component diagrams, lifecycle flow, and fault-containment strategy.

---

## 2. Security Warning — Plugins Are NOT Sandboxed
> [!WARNING]
> External plugin JARs execute **in-process inside the host JVM with full OS and JVM process privileges** (filesystem access, `ProcessBuilder`, network sockets, reflection). Classloader isolation prevents accidental internal-host-class coupling and catches `Throwable` / `LinkageError` bugs cleanly, **NOT malicious code execution**. Never install untrusted third-party plugin JARs; any declared fields in `plugin.json` are informational only and do not constitute a security boundary.

---

## 3. Problem Statement
Editor hosts frequently tightly couple extensions to internal UI classes, crash completely when one third-party extension throws an exception or fails binary compatibility (`LinkageError`), overwrite built-in commands silently, or leak `URLClassLoader` handles across plugin reloads.

---

## 4. Objectives
- Define a lean, Swing-free `plugin-api` (`API_VERSION = 1`: `EditorPlugin`, `HostApi`, `EditorEvent`).
- Validate every external JAR's `plugin.json` (`id`, `name`, `version`, `api_version == 1`, `min_host_version <= 1`) before instantiating its `ServiceLoader<EditorPlugin>` service provider.
- Isolate each plugin with `PluginClassLoader` backed by an API-filtering parent classloader (`ApiOnlyParentClassLoader`) that hides internal `host` classes.
- Contain exceptions and `LinkageError` at every activation, deactivation, command execution, and event callback boundary without crashing the host or sibling plugins.
- Release command registrations, listeners, and close every `URLClassLoader` reliably on unload/reload (`ClosedLoaders == LoadedPlugins`).

---

## 5. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — multi-module Maven reactor, `ServiceLoader`, `URLClassLoader.close()`, records, switch expressions.
- **Serialization**: Jackson (`jackson-databind` `2.23.0`) for strict `plugin.json` manifest parsing.
- **UI**: Swing editor host (`HostFrame`) with dynamic Plugins menu and jump-to-line cursor control.
- **Packaging & Quality**: `maven-jar-plugin` (`3.5.1`), `maven-shade-plugin` (`3.6.2` on `host`), JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Internet / External Service Required**: No.

---

## 6. Folder Structure
```text
06-Custom-IDE-Plugin/
├── config/checkstyle.xml
├── docs/ARCHITECTURE.md
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
├── plugin-api/
│   ├── pom.xml
│   └── src/main/java/dev/javaprojects/ideplugin/api/
│       ├── EditorEvent.java
│       ├── EditorPlugin.java
│       └── HostApi.java
├── plugins/
│   ├── todo-finder/
│   ├── trim-whitespace/
│   └── word-count/
└── host/
    ├── pom.xml
    └── src/
        ├── main/java/dev/javaprojects/ideplugin/host/
        │   ├── CommandRegistry.java
        │   ├── HostApiImpl.java
        │   ├── HostFrame.java
        │   ├── Main.java
        │   ├── PluginClassLoader.java
        │   ├── PluginException.java
        │   ├── PluginManager.java
        │   └── PluginManifest.java
        └── test/java/dev/javaprojects/ideplugin/host/
            └── PluginHostTest.java
```

---

## 7. Prerequisites
- **JDK 21+** (`java` and `javac`)
- Desktop display for Swing `HostFrame` (`--demo` and core tests run headlessly)

---

## 8. Build and Run

### Windows (PowerShell / CMD)
```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp clean verify -Pquality
java -jar host\target\custom-ide-host-1.0.0.jar --plugins plugins
java -jar host\target\custom-ide-host-1.0.0.jar --demo --plugins plugins
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar host/target/custom-ide-host-1.0.0.jar --plugins plugins
java -jar host/target/custom-ide-host-1.0.0.jar --demo --plugins plugins
```

---

## 9. How to Use
- Launch the Swing host GUI (loading compiled plugin JARs placed into `--plugins <dir>`):
  - `java -jar host/target/custom-ide-host-1.0.0.jar --plugins plugins`
- Execute the automated CLI plugin verification demo (stages built plugin JARs from `plugins/*/target`, activates all 3 plugins, runs `todo-finder`, `trim-whitespace`, `word-count`, verifies trailing newline trimming, and closes all 3 classloaders):
  - `java -jar host/target/custom-ide-host-1.0.0.jar --demo --plugins plugins`
- Print usage options:
  - `java -jar host/target/custom-ide-host-1.0.0.jar --help`

---

## 10. Sample Output (`--demo --plugins plugins`)
```text
[todo-finder] TodoFinderPlugin activated.
Loaded plugin todo-finder v1.0.0 (TODO & FIXME Finder)
[trim-whitespace] TrimWhitespacePlugin activated.
Loaded plugin trim-whitespace v1.0.0 (Trim Trailing Whitespace)
[word-count] WordCountPlugin activated.
Loaded plugin word-count v1.0.0 (Word Count)
[todo-finder] Found 1 TODO/FIXME item(s).
JumpLine=2
Dialog[TODO / FIXME Matches (1)]: Line 2: // TODO: fix bug
[trim-whitespace] Trimmed trailing whitespace cleanly.
[word-count] Lines: 4 | Words: 9 | Chars: 40
Dialog[Word Count]: Lines: 4 | Words: 9 | Chars: 40
LoadedPlugins=3 CommandsExecuted=3 ClosedLoaders=3 CleanTrailingNewline=true
```

---

## 11. Testing Instructions
```bash
./mvnw -B -ntp clean verify -Pquality
```
`PluginHostTest` executes `4/4` tests cleanly (`0` failures, `0` skipped), Checkstyle passes with `0` violations, and SpotBugs reports `0` bugs. JaCoCo line coverage across `custom-ide-host` core non-UI/non-`Main` classes is `209/240` (`87.1%`), and `254/319` (`79.6%`) across all non-`Main` classes including Swing `HostFrame`. Covered scenarios include invalid manifests, incompatible `api_version`, missing `ServiceLoader` entries, `LinkageError` boundary containment, duplicate command rejection, 100x load/unload verifying `close()` invocation on every `URLClassLoader`, full JAR integration across all 3 bundled plugins, and EDT Swing `HostFrame` initialization/disposal.

---

## 12. Known Limitations & Engineering Decisions
- **In-Process Trust Model**: Plugins run inside the host JVM with full OS privileges; `PluginClassLoader` provides API boundary isolation and unloadability, not untrusted code sandboxing.
- **Synchronous Command Execution**: Plugin commands execute cleanly on the host dispatch thread; external plugins performing network or heavy disk work should avoid blocking UI responsiveness.
- **Reload GC Semantics**: `PluginManager.unloadAll()` clears registries, listener references, and calls `URLClassLoader.close()`; JVM metaspace collection relies on plugins not retaining external static GC roots.
