package dev.javaprojects.ideplugin.host;

import dev.javaprojects.ideplugin.api.HostApi;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.Objects;

/**
 * Isolated per-plugin {@link URLClassLoader} whose parent filtering loader exposes ONLY JDK
 * packages and {@code dev.javaprojects.ideplugin.api.*}, preventing accidental coupling to host
 * implementation internals, and firing a close hook for deterministic unload verification.
 */
public final class PluginClassLoader extends URLClassLoader {
  private final String pluginId;
  private final Runnable closeHook;
  private boolean closed;

  /** Parent loader exposing only standard JDK types and stable {@code plugin-api} interfaces. */
  public static final class ApiOnlyParentClassLoader extends ClassLoader {
    private final ClassLoader hostLoader = HostApi.class.getClassLoader();

    /** Creates a strict API-filtering parent classloader. */
    public ApiOnlyParentClassLoader() {
      super(ClassLoader.getPlatformClassLoader());
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
      if (name.startsWith("dev.javaprojects.ideplugin.api.")) {
        return hostLoader.loadClass(name);
      }
      if (name.startsWith("dev.javaprojects.ideplugin.host.")) {
        throw new ClassNotFoundException("Plugin blocked from accessing internal host class: " + name);
      }
      return super.loadClass(name, resolve);
    }
  }

  /** Creates a child-isolated URLClassLoader for {@code jarUrl} cleanly. */
  public PluginClassLoader(String pluginId, URL jarUrl, Runnable closeHook) {
    super(new URL[] {Objects.requireNonNull(jarUrl, "jarUrl")}, new ApiOnlyParentClassLoader());
    this.pluginId = Objects.requireNonNull(pluginId, "pluginId");
    this.closeHook = closeHook;
  }

  public String pluginId() {
    return pluginId;
  }

  public boolean isClosed() {
    return closed;
  }

  @Override
  public void close() throws IOException {
    if (!closed) {
      closed = true;
      try {
        super.close();
      } finally {
        if (closeHook != null) {
          closeHook.run();
        }
      }
    }
  }
}
