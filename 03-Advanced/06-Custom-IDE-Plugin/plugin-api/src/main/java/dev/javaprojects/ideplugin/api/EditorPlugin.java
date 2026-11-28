package dev.javaprojects.ideplugin.api;

/** Service Provider Interface implemented by plugin JARs discovered via {@code ServiceLoader}. */
public interface EditorPlugin {
  /** Unique identifier matching {@code plugin.json} {@code id}. */
  String id();

  /** Called after manifest validation to register commands and event listeners. */
  void activate(HostApi host);

  /** Called prior to unloading to clean up plugin-owned resources. */
  void deactivate();
}
