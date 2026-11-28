package dev.javaprojects.ideplugin.host;

import dev.javaprojects.ideplugin.api.EditorPlugin;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.ServiceLoader;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * Discovers, manifest-validates, isolates via per-plugin {@link PluginClassLoader}, activates with
 * strict exception/{@link LinkageError} containment, unloads, and hot-reloads plugin JARs cleanly.
 */
public final class PluginManager {
  /** Active loaded plugin tuple retaining references solely while loaded. */
  public record LoadedPlugin(
      PluginManifest manifest, PluginClassLoader classLoader, EditorPlugin instance) {}

  /** Report returned by directory discovery listing loaded ids and per-JAR rejection errors. */
  public record LoadReport(List<String> loadedIds, Map<String, String> rejectedFiles) {}

  private final HostApiImpl.EditorBuffer buffer;
  private final CommandRegistry registry;
  private final Consumer<String> logger;
  private final BiConsumer<String, String> messagePresenter;
  private final Consumer<String> onClassLoaderClosedHook;
  private final Map<String, LoadedPlugin> loaded = new LinkedHashMap<>();

  /** Constructs a plugin lifecycle manager. */
  public PluginManager(
      HostApiImpl.EditorBuffer buffer,
      CommandRegistry registry,
      Consumer<String> logger,
      BiConsumer<String, String> messagePresenter,
      Consumer<String> onClassLoaderClosedHook) {
    this.buffer = Objects.requireNonNull(buffer, "buffer");
    this.registry = Objects.requireNonNull(registry, "registry");
    this.logger = Objects.requireNonNull(logger, "logger");
    this.messagePresenter = Objects.requireNonNull(messagePresenter, "messagePresenter");
    this.onClassLoaderClosedHook = onClassLoaderClosedHook;
  }

  /** Scans {@code pluginsDir} for {@code *.jar}, isolating failures per JAR cleanly. */
  public LoadReport loadDirectory(Path pluginsDir) {
    Objects.requireNonNull(pluginsDir, "pluginsDir");
    final List<String> successes = new ArrayList<>();
    final Map<String, String> failures = new LinkedHashMap<>();
    if (!Files.isDirectory(pluginsDir)) {
      return new LoadReport(successes, failures);
    }
    final List<Path> jars;
    try (var stream = Files.list(pluginsDir)) {
      jars =
          stream
              .filter(Files::isRegularFile)
              .filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar"))
              .sorted(Comparator.comparing(p -> p.getFileName().toString().toLowerCase(Locale.ROOT)))
              .toList();
    } catch (IOException ex) {
      throw new PluginException("Failed scanning plugins directory: " + pluginsDir, ex);
    }

    for (Path jarPath : jars) {
      try {
        String id = loadSingleJar(jarPath);
        successes.add(id);
      } catch (Throwable ex) {
        String msg = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
        failures.put(jarPath.getFileName().toString(), msg);
        logger.accept("Rejected plugin '" + jarPath.getFileName() + "': " + msg);
      }
    }
    return new LoadReport(List.copyOf(successes), Map.copyOf(failures));
  }

  /** Validates manifest, instantiates isolated classloader + ServiceLoader SPI, and activates. */
  public synchronized String loadSingleJar(Path jarPath) {
    Objects.requireNonNull(jarPath, "jarPath");
    PluginManifest manifest = readAndValidateManifest(jarPath);
    if (loaded.containsKey(manifest.id())) {
      throw new PluginException("Duplicate plugin id already loaded: " + manifest.id());
    }

    PluginClassLoader cl = null;
    try {
      cl =
          new PluginClassLoader(
              manifest.id(),
              jarPath.toAbsolutePath().normalize().toUri().toURL(),
              onClassLoaderClosedHook == null
                  ? null
                  : () -> onClassLoaderClosedHook.accept(manifest.id()));

      ServiceLoader<EditorPlugin> loader = ServiceLoader.load(EditorPlugin.class, cl);
      EditorPlugin plugin = null;
      for (EditorPlugin candidate : loader) {
        plugin = candidate;
        break;
      }
      if (plugin == null) {
        throw new PluginException(
            "Missing ServiceLoader entry META-INF/services/" + EditorPlugin.class.getName()
                + " in " + jarPath.getFileName());
      }
      if (!manifest.id().equals(plugin.id())) {
        throw new PluginException(
            "Plugin SPI id '" + plugin.id() + "' mismatches manifest id '" + manifest.id() + "'");
      }

      HostApiImpl scopedApi =
          new HostApiImpl(manifest.id(), buffer, registry, logger, messagePresenter, null);
      try {
        plugin.activate(scopedApi);
      } catch (Throwable ex) {
        registry.unregisterAllForPlugin(manifest.id());
        throw new PluginException(
            "Plugin '" + manifest.id() + "' threw during activate(): " + ex, ex);
      }

      loaded.put(manifest.id(), new LoadedPlugin(manifest, cl, plugin));
      logger.accept(
          "Loaded plugin " + manifest.id() + " v" + manifest.version()
              + " (" + manifest.name() + ")");
      return manifest.id();
    } catch (Throwable ex) {
      registry.unregisterAllForPlugin(manifest.id());
      closeQuietly(cl);
      if (ex instanceof PluginException pe) {
        throw pe;
      }
      throw new PluginException("Failed loading plugin JAR '" + jarPath.getFileName() + "': " + ex,
          ex);
    }
  }

  /** Deactivates plugin, detaches commands/listeners, drops references, and closes classloader. */
  public synchronized boolean unload(String pluginId) {
    LoadedPlugin entry = loaded.remove(pluginId);
    if (entry == null) {
      return false;
    }
    try {
      entry.instance().deactivate();
    } catch (Throwable ex) {
      logger.accept("Plugin '" + pluginId + "' threw during deactivate(): " + ex);
    } finally {
      registry.unregisterAllForPlugin(pluginId);
      closeQuietly(entry.classLoader());
    }
    return true;
  }

  /** Unloads every active plugin and performs clean rediscovery in {@code pluginsDir}. */
  public synchronized LoadReport reloadAll(Path pluginsDir) {
    for (String id : List.copyOf(loaded.keySet())) {
      unload(id);
    }
    return loadDirectory(pluginsDir);
  }

  /** Unloads all plugins cleanly on host shutdown. */
  public synchronized void unloadAll() {
    for (String id : List.copyOf(loaded.keySet())) {
      unload(id);
    }
  }

  /** Lists active loaded plugins. */
  public synchronized List<PluginManifest> activeManifests() {
    return loaded.values().stream().map(LoadedPlugin::manifest).toList();
  }

  private static PluginManifest readAndValidateManifest(Path jarPath) {
    try (JarFile jar = new JarFile(jarPath.toFile())) {
      JarEntry entry = jar.getJarEntry("plugin.json");
      if (entry == null) {
        throw new PluginException("Missing plugin.json in " + jarPath.getFileName());
      }
      try (InputStream in = jar.getInputStream(entry)) {
        String raw = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        return PluginManifest.parseAndValidate(raw);
      }
    } catch (IOException ex) {
      throw new PluginException(
          "Unable to open plugin JAR '" + jarPath.getFileName() + "': " + ex.getMessage(), ex);
    }
  }

  private static void closeQuietly(PluginClassLoader cl) {
    if (cl != null) {
      try {
        cl.close();
      } catch (IOException ignored) {
        // Best-effort close on failed or unloaded plugin classloader.
      }
    }
  }
}
