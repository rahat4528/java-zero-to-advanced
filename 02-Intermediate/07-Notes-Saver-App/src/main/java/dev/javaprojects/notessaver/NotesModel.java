package dev.javaprojects.notessaver;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * UI-independent application state model orchestrating active note buffers, 1-second debounced
 * autosave, unsaved-edits close protection, and `.md`/`.txt` exports.
 */
public final class NotesModel {
  /** Decision returned by UI or prompt when closing with unsaved edits. */
  public enum CloseDecision {
    SAVE,
    DISCARD,
    CANCEL
  }

  private final NoteRepository repository;
  private final Debouncer debouncer;

  private Long activeNoteId;
  private String draftTitle = "";
  private String draftBody = "";
  private String draftTagsCsv = "";
  private boolean draftPinned;
  private boolean dirty;
  private Runnable onSavedCallback;

  /** Creates a model wired to {@code repository} and debounced autosave scheduler. */
  public NotesModel(NoteRepository repository, Scheduler scheduler, Duration autosaveDelay) {
    this.repository = Objects.requireNonNull(repository, "repository must not be null");
    this.debouncer = new Debouncer(scheduler, autosaveDelay);
  }

  /** Registers a listener invoked after debounced saves complete. */
  public synchronized void setOnSavedCallback(Runnable onSavedCallback) {
    this.onSavedCallback = onSavedCallback;
  }

  /** Selects an existing note into the editor buffer cleanly without marking it dirty. */
  public synchronized void loadNote(Note note) {
    Objects.requireNonNull(note, "note must not be null");
    debouncer.cancelPending();
    this.activeNoteId = note.id();
    this.draftTitle = note.title();
    this.draftBody = note.body();
    this.draftTagsCsv = TagParser.join(note.tags());
    this.draftPinned = note.pinned();
    this.dirty = false;
  }

  /** Creates and selects a new saved note immediately. */
  public synchronized Note createNewNote(String title) {
    debouncer.cancelPending();
    Note created = repository.create(title, "", "", false);
    loadNote(created);
    return created;
  }

  /** Applies an editor change to in-memory buffer and schedules debounced autosave. */
  public synchronized void editDraft(String title, String body, String tagsCsv, boolean pinned) {
    this.draftTitle = title == null ? "" : title;
    this.draftBody = body == null ? "" : body;
    this.draftTagsCsv = tagsCsv == null ? "" : tagsCsv;
    this.draftPinned = pinned;
    this.dirty = true;
    debouncer.trigger(this::flushSaveIfDirty);
  }

  /** Saves current draft immediately if modified and clears the dirty flag. */
  public synchronized Optional<Note> saveNow() {
    debouncer.cancelPending();
    if (draftTitle.isBlank()) {
      throw new NotesException("Note title cannot be blank");
    }
    Note saved =
        activeNoteId == null
            ? repository.create(draftTitle, draftBody, draftTagsCsv, draftPinned)
            : repository.update(
                activeNoteId, draftTitle, draftBody, draftTagsCsv, draftPinned);
    this.activeNoteId = saved.id();
    this.draftTitle = saved.title();
    this.draftTagsCsv = TagParser.join(saved.tags());
    this.dirty = false;
    if (onSavedCallback != null) {
      onSavedCallback.run();
    }
    return Optional.of(saved);
  }

  /** Guards application exit against silent loss of unsaved modifications. */
  public boolean attemptClose(Supplier<CloseDecision> unsavedPrompt) {
    Objects.requireNonNull(unsavedPrompt, "unsavedPrompt must not be null");
    if (!isDirty()) {
      debouncer.cancelPending();
      return true;
    }
    CloseDecision decision = unsavedPrompt.get();
    if (decision == null || decision == CloseDecision.CANCEL) {
      return false;
    }
    if (decision == CloseDecision.SAVE) {
      saveNow();
    } else {
      synchronized (this) {
        debouncer.cancelPending();
        dirty = false;
      }
    }
    return true;
  }

  /** Exports {@code note} cleanly to Markdown or plain text UTF-8 file. */
  public static void exportNote(Note note, Path targetPath, boolean markdown) {
    Objects.requireNonNull(note, "note must not be null");
    Objects.requireNonNull(targetPath, "targetPath must not be null");
    StringBuilder sb = new StringBuilder();
    if (markdown) {
      sb.append("# ").append(note.title()).append('\n');
      if (!note.tags().isEmpty()) {
        sb.append("\nTags: ").append(TagParser.join(note.tags())).append('\n');
      }
      sb.append('\n').append(note.body()).append('\n');
    } else {
      sb.append(note.title()).append('\n');
      sb.append("=".repeat(note.title().length())).append('\n');
      if (!note.tags().isEmpty()) {
        sb.append("Tags: ").append(TagParser.join(note.tags())).append('\n');
      }
      sb.append('\n').append(note.body()).append('\n');
    }
    try {
      Path parent = targetPath.toAbsolutePath().normalize().getParent();
      if (parent != null) {
        Files.createDirectories(parent);
      }
      Files.writeString(targetPath, sb.toString(), StandardCharsets.UTF_8);
    } catch (IOException ex) {
      throw new NotesException("Failed exporting note to " + targetPath, ex);
    }
  }

  /** Returns {@code true} when uncommitted edits await save. */
  public synchronized boolean isDirty() {
    return dirty;
  }

  /** Returns currently selected note id, or {@code null} if blank draft. */
  public synchronized Long activeNoteId() {
    return activeNoteId;
  }

  private synchronized void flushSaveIfDirty() {
    if (dirty && !draftTitle.isBlank()) {
      saveNow();
    }
  }
}
