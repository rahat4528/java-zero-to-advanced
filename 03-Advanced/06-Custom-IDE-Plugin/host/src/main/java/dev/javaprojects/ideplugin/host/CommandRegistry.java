package dev.javaprojects.ideplugin.host;

import dev.javaprojects.ideplugin.api.EditorEvent;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Thread-safe registry tracking active plugin commands and event listeners cleanly, rejecting
 * duplicate command identifiers and detaching all registrations automatically upon plugin unload.
 */
public final class CommandRegistry {
  /** Registered menu/palette command descriptor bound to its owning plugin id. */
  public record RegisteredCommand(
      String id, String label, String pluginId, Runnable action) {}

  private final Map<String, RegisteredCommand> commands = new LinkedHashMap<>();
  private final Map<String, List<Consumer<EditorEvent>>> listenersByPlugin = new LinkedHashMap<>();

  /** Registers a uniquely named command for {@code pluginId}, rejecting duplicate ids cleanly. */
  public synchronized void register(
      String pluginId, String commandId, String label, Runnable action) {
    if (commandId == null || commandId.isBlank()) {
      throw new PluginException("Command id must not be blank");
    }
    if (label == null || label.isBlank()) {
      throw new PluginException("Command label must not be blank");
    }
    Objects.requireNonNull(action, "action");
    String key = commandId.trim();
    if (commands.containsKey(key)) {
      throw new PluginException("Duplicate command id registered: " + key);
    }
    commands.put(key, new RegisteredCommand(key, label.trim(), pluginId, action));
  }

  /** Registers an event subscriber owned by {@code pluginId}. */
  public synchronized void subscribe(String pluginId, Consumer<EditorEvent> listener) {
    Objects.requireNonNull(listener, "listener");
    listenersByPlugin.computeIfAbsent(pluginId, ignored -> new ArrayList<>()).add(listener);
  }

  /** Removes every command and event subscriber belonging to {@code pluginId}. */
  public synchronized void unregisterAllForPlugin(String pluginId) {
    commands.entrySet().removeIf(entry -> pluginId.equals(entry.getValue().pluginId()));
    listenersByPlugin.remove(pluginId);
  }

  /** Lists active commands in insertion order cleanly. */
  public synchronized List<RegisteredCommand> listCommands() {
    return List.copyOf(commands.values());
  }

  /**
   * Executes a registered command inside a strict {@link Throwable} containment boundary so faulty
   * plugin code cannot crash the host JVM or UI loop.
   */
  public void executeSafely(String commandId, Consumer<String> errorLogger) {
    final RegisteredCommand cmd;
    synchronized (this) {
      cmd = commands.get(commandId);
    }
    if (cmd == null) {
      throw new PluginException("Unknown command id: " + commandId);
    }
    try {
      cmd.action().run();
    } catch (Throwable ex) {
      errorLogger.accept(
          "Plugin '" + cmd.pluginId() + "' command '" + commandId + "' failed: " + ex);
    }
  }

  /** Publishes an {@link EditorEvent} safely to every active subscriber cleanly. */
  public void publishEvent(EditorEvent event, Consumer<String> errorLogger) {
    final List<Map.Entry<String, List<Consumer<EditorEvent>>>> snapshot;
    synchronized (this) {
      snapshot =
          listenersByPlugin.entrySet().stream()
              .map(e -> Map.entry(e.getKey(), List.copyOf(e.getValue())))
              .toList();
    }
    for (var entry : snapshot) {
      for (Consumer<EditorEvent> listener : entry.getValue()) {
        try {
          listener.accept(event);
        } catch (Throwable ex) {
          errorLogger.accept("Plugin '" + entry.getKey() + "' listener threw: " + ex);
        }
      }
    }
  }
}
