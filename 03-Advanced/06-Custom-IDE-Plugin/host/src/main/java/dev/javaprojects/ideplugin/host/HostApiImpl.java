package dev.javaprojects.ideplugin.host;

import dev.javaprojects.ideplugin.api.EditorEvent;
import dev.javaprojects.ideplugin.api.HostApi;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/** Scoped {@link HostApi} capability proxy issued individually to each loaded plugin. */
public final class HostApiImpl implements HostApi {
  /** Buffer access interface decoupling plugin execution from concrete Swing components. */
  public interface EditorBuffer {
    /** Reads full normalized buffer text. */
    String getText();

    /** Replaces slice {@code [start, end)} cleanly. */
    void replaceRange(int start, int end, String replacement);

    /** Moves caret to 1-based line cleanly. */
    void jumpToLine(int oneBasedLine);
  }

  private final String pluginId;
  private final EditorBuffer buffer;
  private final CommandRegistry registry;
  private final Consumer<String> logger;
  private final BiConsumer<String, String> messagePresenter;
  private final IntConsumer lineJumpListener;

  /** Constructs a plugin-scoped API handle. */
  public HostApiImpl(
      String pluginId,
      EditorBuffer buffer,
      CommandRegistry registry,
      Consumer<String> logger,
      BiConsumer<String, String> messagePresenter,
      IntConsumer lineJumpListener) {
    this.pluginId = Objects.requireNonNull(pluginId, "pluginId");
    this.buffer = Objects.requireNonNull(buffer, "buffer");
    this.registry = Objects.requireNonNull(registry, "registry");
    this.logger = Objects.requireNonNull(logger, "logger");
    this.messagePresenter = Objects.requireNonNull(messagePresenter, "messagePresenter");
    this.lineJumpListener = lineJumpListener;
  }

  @Override
  public void log(String message) {
    logger.accept("[" + pluginId + "] " + message);
  }

  @Override
  public String getText() {
    return buffer.getText();
  }

  @Override
  public void replaceRange(int start, int end, String replacement) {
    buffer.replaceRange(start, end, replacement);
  }

  @Override
  public void showMessage(String title, String body) {
    messagePresenter.accept(title, body);
  }

  @Override
  public void registerCommand(String id, String label, Runnable action) {
    registry.register(pluginId, id, label, action);
  }

  @Override
  public void subscribe(Consumer<EditorEvent> listener) {
    registry.subscribe(pluginId, listener);
  }

  @Override
  public void jumpToLine(int oneBasedLine) {
    buffer.jumpToLine(oneBasedLine);
    if (lineJumpListener != null) {
      lineJumpListener.accept(oneBasedLine);
    }
  }
}
