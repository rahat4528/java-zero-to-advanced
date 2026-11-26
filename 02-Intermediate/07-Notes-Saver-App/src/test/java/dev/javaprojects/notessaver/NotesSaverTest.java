package dev.javaprojects.notessaver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.GraphicsEnvironment;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class NotesSaverTest {
  private static final class MutableClock extends Clock {
    private Instant now;

    MutableClock(Instant initial) {
      this.now = initial;
    }

    void advanceSeconds(long secs) {
      now = now.plusSeconds(secs);
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return now;
    }
  }

  private static final class FakeScheduler implements Scheduler {
    private static final class ScheduledTask implements Cancellable {
      final Duration delay;
      final Runnable task;
      boolean cancelled;
      boolean executed;

      ScheduledTask(Duration delay, Runnable task) {
        this.delay = delay;
        this.task = task;
      }

      @Override
      public void cancel() {
        cancelled = true;
      }
    }

    private final List<ScheduledTask> tasks = new ArrayList<>();

    @Override
    public Cancellable schedule(Duration delay, Runnable task) {
      ScheduledTask entry = new ScheduledTask(delay, task);
      tasks.add(entry);
      return entry;
    }

    int flushPending() {
      int ran = 0;
      for (ScheduledTask st : List.copyOf(tasks)) {
        if (!st.cancelled && !st.executed) {
          st.executed = true;
          st.task.run();
          ran++;
        }
      }
      return ran;
    }

    @Override
    public void close() {
      tasks.clear();
    }
  }

  @Test
  void validatesTagParsingCrudPinnedOrderTrashRestoreSearchSpecialCharsAndBackup(
      @TempDir Path dir) throws Exception {
    assertEquals(List.of(), TagParser.parse("  , ,   "));
    assertEquals(
        List.of("Java", "sql", "architecture"),
        TagParser.parse(" Java, sql , SQL , architecture , java , , "));

    MutableClock clock = new MutableClock(Instant.parse("2026-06-01T10:00:00Z"));
    try (NoteRepository repo = NoteRepository.openInMemory(clock)) {
      Note n1 =
          repo.create(
              "Tax 100% Guide", "Formula C++ & foo_bar 'quoted'", "Finance, work", false);
      clock.advanceSeconds(10);
      Note n2 = repo.create("Pinned Checklist", "Remember backup!", "ops", true);
      clock.advanceSeconds(10);
      Note n3 = repo.update(n1.id(), "Tax 100% Guide v2", n1.body(), "Finance, tax", false);
      assertEquals("Tax 100% Guide v2", n3.title());

      // Pinned note sorts ahead of newer unpinned note
      List<Note> active = repo.listNotes(false);
      assertEquals(List.of(n2.id(), n3.id()), active.stream().map(Note::id).toList());

      // Special characters search must safely find matching note without FTS syntax crash
      assertEquals(1, repo.search("100%", false).size());
      assertEquals(1, repo.search("foo_bar", false).size());
      assertEquals(1, repo.search("C++", false).size());
      assertEquals(1, repo.search("'quoted'", false).size());
      assertEquals(1, repo.search("backup", false).size());

      // Trash and restore lifecycle
      repo.moveToTrash(n3.id());
      assertEquals(1, repo.listNotes(false).size());
      assertEquals(1, repo.listNotes(true).size());
      repo.restoreFromTrash(n3.id());
      assertEquals(2, repo.listNotes(false).size());
      assertEquals(0, repo.listNotes(true).size());

      // DB backup preserves active and trashed notes cleanly
      Path backupFile = dir.resolve("notes_backup.db");
      repo.backupTo(backupFile);
      assertTrue(Files.exists(backupFile));
      try (NoteRepository restored = NoteRepository.openFile(backupFile, clock)) {
        assertEquals(2, restored.listNotes(false).size());
      }

      // Export .md and .txt
      Path mdOut = dir.resolve("note.md");
      NotesModel.exportNote(n2, mdOut, true);
      String md = Files.readString(mdOut, StandardCharsets.UTF_8);
      assertTrue(md.startsWith("# Pinned Checklist"));
    }
  }

  @Test
  void testsDebouncedAutosaveTwoRapidEditsAndUnsavedCloseGuard() {
    MutableClock clock = new MutableClock(Instant.parse("2026-06-01T12:00:00Z"));
    try (NoteRepository repo = NoteRepository.openInMemory(clock);
        FakeScheduler scheduler = new FakeScheduler()) {
      NotesModel model = new NotesModel(repo, scheduler, Duration.ofSeconds(1));
      AtomicInteger saves = new AtomicInteger(0);
      model.setOnSavedCallback(saves::incrementAndGet);

      Note initial = model.createNewNote("Draft Alpha");
      assertFalse(model.isDirty());

      // Two rapid edits within idle window cancel the first timer and trigger ONE save total
      model.editDraft("Draft Alpha", "First line", "tag1", false);
      model.editDraft("Draft Alpha", "First line updated", "tag1, tag2", true);
      assertTrue(model.isDirty());

      int executed = scheduler.flushPending();
      assertEquals(1, executed);
      assertEquals(1, saves.get());
      assertFalse(model.isDirty());

      Note reloaded = repo.findById(initial.id()).orElseThrow();
      assertEquals("First line updated", reloaded.body());
      assertTrue(reloaded.pinned());

      // Unsaved-close guard: CANCEL blocks close and preserves edits
      model.editDraft("Draft Alpha", "Unsaved trailing edit", "tag1", true);
      assertTrue(model.isDirty());
      assertFalse(model.attemptClose(() -> NotesModel.CloseDecision.CANCEL));
      assertTrue(model.isDirty());

      // Unsaved-close guard: SAVE flushes edits and allows close
      assertTrue(model.attemptClose(() -> NotesModel.CloseDecision.SAVE));
      assertFalse(model.isDirty());
      assertEquals("Unsaved trailing edit", repo.findById(initial.id()).orElseThrow().body());

      // HTML sanitization check against <script> injection
      MarkdownRenderer renderer = new MarkdownRenderer();
      String html = renderer.renderToSafeHtml("<script>bad()</script>", "<script>alert(1)</script>");
      assertFalse(html.contains("<script>"));
      assertTrue(html.contains("&lt;script&gt;"));

      assertThrows(NotesException.class, () -> repo.create("  ", "body", "", false));
    }
  }

  @Test
  void uiSmokeTestLoadsNoteFiltersSearchAndSanitizesPreviewOnEdt() throws Exception {
    Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Requires non-headless display");
    MutableClock clock = new MutableClock(Instant.parse("2026-06-01T15:00:00Z"));
    try (NoteRepository repo = NoteRepository.openInMemory(clock);
        FakeScheduler scheduler = new FakeScheduler()) {
      repo.create("Architecture Memo", "Use **Java** and <script>x</script> safely", "core", true);
      repo.create("Grocery List", "Milk, Bread", "home", false);

      SwingUtilities.invokeAndWait(
          () -> {
            NotesFrame frame = new NotesFrame(repo, scheduler);
            assertEquals(2, frame.displayedNoteCount());
            String previewHtml = frame.previewHtmlText();
            assertFalse(previewHtml.contains("<script>"));

            frame.setSearchText("Grocery");
            assertEquals(1, frame.displayedNoteCount());
            frame.dispose();
          });
    }
  }
}
