package dev.javaprojects.ideplugin.api;

import java.util.function.Consumer;

/**
 * Stable host extension contract exposed to in-process plugins.
 *
 * <p><strong>Security note:</strong> Plugins run in-process without a security sandbox and share
 * full JVM privileges.
 */
public interface HostApi {
  /** Binary/source contract version incremented on breaking API changes. */
  int API_VERSION = 1;

  /** Host implementation compatibility version checked against plugin {@code min_host_version}. */
  int HOST_VERSION = 1;

  /** Returns active host API version (`1`). */
  default int apiVersion() {
    return API_VERSION;
  }

  /** Appends an informational entry to the host plugin console log. */
  void log(String message);

  /** Reads full normalized buffer text cleanly. */
  String getText();

  /** Replaces characters in half-open interval {@code [start, end)} with {@code replacement}. */
  void replaceRange(int start, int end, String replacement);

  /** Displays a non-blocking informational message dialog/panel to the user. */
  void showMessage(String title, String body);

  /** Registers a menu/palette command with unique {@code id}; rejects duplicate command ids. */
  void registerCommand(String id, String label, Runnable action);

  /** Subscribes to editor events (automatically detached on plugin unload). */
  void subscribe(Consumer<EditorEvent> listener);

  /** Navigates cursor to the requested 1-based line number (`goToLine`). */
  default void jumpToLine(int oneBasedLine) {
    // Optional navigation capability implemented by editor hosts.
  }
}
