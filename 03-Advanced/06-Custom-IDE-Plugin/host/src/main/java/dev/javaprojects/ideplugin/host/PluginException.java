package dev.javaprojects.ideplugin.host;

/** Domain exception raised on plugin manifest, classloader, or command registration errors. */
public final class PluginException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  /** Constructs a plugin host exception with an explanatory error message. */
  public PluginException(String message) {
    super(message);
  }

  /** Constructs a plugin host exception wrapping an underlying load/I/O cause. */
  public PluginException(String message, Throwable cause) {
    super(message, cause);
  }
}
