package dev.javaprojects.codeeditor;

import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Daemon {@link WatchService} monitor alerting open editor tabs whenever files change on disk
 * externally cleanly.
 */
public final class FileWatcherService implements AutoCloseable {
  private final WatchService watchService;
  private final Map<WatchKey, Path> watchedDirs = new ConcurrentHashMap<>();
  private final Consumer<Path> onExternalModify;
  private final Thread workerThread;
  private volatile boolean closed;

  /** Starts a named daemon watcher thread invoking {@code onExternalModify} per changed file. */
  public FileWatcherService(Consumer<Path> onExternalModify) {
    this.onExternalModify = Objects.requireNonNull(onExternalModify, "onExternalModify");
    try {
      this.watchService = FileSystems.getDefault().newWatchService();
    } catch (IOException ex) {
      throw new EditorException("Unable to initialize WatchService", ex);
    }
    this.workerThread = new Thread(this::pollEvents, "editor-watch-service");
    this.workerThread.setDaemon(true);
    this.workerThread.start();
  }

  /** Registers parent directory of {@code file} if not already watched. */
  public void watchParentOf(Path file) {
    if (file == null || closed) {
      return;
    }
    Path parent = file.toAbsolutePath().normalize().getParent();
    if (parent == null || watchedDirs.containsValue(parent)) {
      return;
    }
    try {
      WatchKey key = parent.register(watchService, StandardWatchEventKinds.ENTRY_MODIFY);
      watchedDirs.put(key, parent);
    } catch (IOException ignored) {
      // Unwatchable directories fail silently without disrupting editing.
    }
  }

  private void pollEvents() {
    while (!closed) {
      WatchKey key;
      try {
        key = watchService.take();
      } catch (InterruptedException ex) {
        Thread.currentThread().interrupt();
        break;
      } catch (Exception ex) {
        break;
      }
      Path dir = watchedDirs.get(key);
      if (dir != null) {
        for (WatchEvent<?> event : key.pollEvents()) {
          if (event.kind() == StandardWatchEventKinds.ENTRY_MODIFY
              && event.context() instanceof Path rel) {
            onExternalModify.accept(dir.resolve(rel).toAbsolutePath().normalize());
          }
        }
      }
      if (!key.reset()) {
        watchedDirs.remove(key);
      }
    }
  }

  @Override
  public void close() {
    closed = true;
    try {
      watchService.close();
    } catch (IOException ignored) {
      // Ignore shutdown close error cleanly.
    }
    workerThread.interrupt();
  }
}
