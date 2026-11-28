# Architecture — 06-Custom-IDE-Plugin

## 1. Overview & Goals
**06-Custom-IDE-Plugin** is a Maven multi-module extensible Java 21 text-editor host (`plugin-api`, `host`, `plugins/word-count`, `plugins/todo-finder`, `plugins/trim-whitespace`) completely independent from `02-Java-Code-Editor`. External JAR plugins placed in `plugins/*.jar` are validated via embedded `plugin.json` manifests, isolated behind per-plugin `URLClassLoader` instances whose parent filtering loader exposes only `plugin-api` and JDK types, instantiated through `ServiceLoader<EditorPlugin>`, guarded at every invocation boundary, and cleanly unloaded/reloaded.

---

## 2. Multi-Module Layout

| Module | Artifact | Responsibility |
| --- | --- | --- |
| `plugin-api` | `plugin-api` | Zero-Swing stable SDK (`EditorPlugin`, `HostApi`, `EditorEvent`, `API_VERSION = 1`). |
| `plugins/word-count` | `word-count` | Sample plugin counting lines, words, and characters in the active document. |
| `plugins/todo-finder` | `todo-finder` | Sample plugin scanning `TODO`/`FIXME` comments and offering click-to-jump line navigation. |
| `plugins/trim-whitespace` | `trim-whitespace` | Sample plugin stripping trailing whitespace per line and ensuring one trailing newline. |
| `host` | `host` | Manifest parser/validator (`PluginManifest`), `PluginClassLoader` (filtering API parent + `close()` hook), `PluginManager` (load/unload/reload/fault containment), `HostApiImpl`, `CommandRegistry`, Swing `HostFrame`, and `--demo` CLI runner. |

---

## 3. Plugin Discovery & ClassLoader Lifecycle
```text
  plugins/<name>.jar
        │
        ├─▶ 1. Read & validate plugin.json (id, name, version, api_version == 1, min_host_version <= 1)
        ├─▶ 2. Open PluginClassLoader(jarUrl, ApiFilteringParentLoader)
        ├─▶ 3. ServiceLoader.load(EditorPlugin.class, classLoader) -> require >= 1 service
        ├─▶ 4. Boundary-guarded call: plugin.activate(HostApiImpl)  [catches Throwable & LinkageError!]
        │
        ▼   Unload / Reload
        ├─▶ 5. plugin.deactivate() [caught], unregister plugin commands & event listeners
        └─▶ 6. Clear LoadedPlugin references & classLoader.close() [triggers close hook for leak verification]
```

---

## 4. Fault Isolation & Error Strategy
- **API-Only Parent Loader**: `ApiFilteringClassLoader` permits child plugins to resolve JDK packages and `dev.javaprojects.ideplugin.api.*`, while blocking direct access to internal `dev.javaprojects.ideplugin.host.*` classes (throwing `ClassNotFoundException` rather than leaking host internals).
- **Duplicate Command Protection**: `CommandRegistry` tracks registered command IDs per plugin and throws/rejects conflicting command registrations cleanly without clobbering existing commands.
- **Boundary Exception & `LinkageError` Containment**: Every plugin activation, deactivation, menu command execution, and event callback runs inside `catch (Throwable t)` so throwing plugins or binary-incompatible JARs log structured errors and mark the offending plugin failed without crashing the editor host.

---

## 5. Security Warning (NOT Sandboxed)
- **Important Security Notice**: Plugins execute **in-process inside the host JVM with full JVM/OS process privileges** (`Files`, `ProcessBuilder`, network sockets, reflection). Neither `SecurityManager` (removed in modern Java) nor OS process isolation is enforced by classloading alone. Only install trusted plugin JARs; `plugin.json` metadata (`permissions`) is informational/declarative only, NOT a cryptographic sandbox boundary.

---

## 6. Known Limitations
- Multi-threaded background operations inside external plugins must marshal Swing UI work responsibly through `HostApi` methods; this sample SDK dispatches command actions synchronously on the caller/EDT thread.
- Hot reload releases all host references and closes each `URLClassLoader`; JVM class unloading occurs on subsequent GC passes provided plugins do not retain external static GC roots (such as runaway threads or JDBC drivers).
