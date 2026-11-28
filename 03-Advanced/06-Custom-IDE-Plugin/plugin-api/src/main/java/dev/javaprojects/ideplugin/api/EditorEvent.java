package dev.javaprojects.ideplugin.api;

/** Event notification broadcast by the editor host to subscribed plugins cleanly. */
public record EditorEvent(Type type, int lineNumber, String detail) {
  /** Supported host lifecycle events dispatched to subscribers. */
  public enum Type {
    TEXT_CHANGED,
    DOCUMENT_OPENED,
    DOCUMENT_SAVED
  }
}
