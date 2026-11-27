package dev.javaprojects.fileexplorer;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import javax.swing.SwingWorker;

/**
 * Cancellable background subtree search worker delegating filesystem traversal to {@link FileOps}.
 */
public final class SearchTask extends SwingWorker<List<FileOps.FileEntry>, Void> {
  private final Path root;
  private final String query;
  private final boolean includeHidden;
  private final AtomicBoolean cancelled = new AtomicBoolean(false);
  private final Consumer<List<FileOps.FileEntry>> onResults;
  private final Consumer<String> onError;

  /** Constructs a background search task under {@code root} matching {@code query}. */
  public SearchTask(
      Path root,
      String query,
      boolean includeHidden,
      Consumer<List<FileOps.FileEntry>> onResults,
      Consumer<String> onError) {
    this.root = Objects.requireNonNull(root, "root");
    this.query = Objects.requireNonNull(query, "query");
    this.includeHidden = includeHidden;
    this.onResults = Objects.requireNonNull(onResults, "onResults");
    this.onError = Objects.requireNonNull(onError, "onError");
  }

  /** Requests cooperative traversal stop plus {@link SwingWorker#cancel(boolean)}. */
  public void requestStop() {
    cancelled.set(true);
    cancel(true);
  }

  @Override
  protected List<FileOps.FileEntry> doInBackground() {
    return FileOps.searchSubtree(root, query, includeHidden, cancelled);
  }

  @Override
  protected void done() {
    if (isCancelled() || cancelled.get()) {
      return;
    }
    try {
      onResults.accept(get());
    } catch (Exception ex) {
      Throwable rootCause = ex.getCause() != null ? ex.getCause() : ex;
      onError.accept(rootCause.getMessage());
    }
  }
}
