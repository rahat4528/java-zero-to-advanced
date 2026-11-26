package dev.javaprojects.notessaver;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.nio.file.Path;
import java.time.Duration;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Objects;
import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JEditorPane;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/**
 * Interactive Swing Notes Workbench combining live FTS5/LIKE note filtering, tag management,
 * trash/restore views, 1-second debounced autosave, safe close prompts, and Markdown HTML preview.
 */
public final class NotesFrame extends JFrame {
  private static final long serialVersionUID = 1L;
  private static final DateTimeFormatter TS_FMT =
      DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneOffset.UTC);

  private final transient NoteRepository repository;
  private final transient Scheduler scheduler;
  private final transient NotesModel model;
  private final transient MarkdownRenderer markdownRenderer = new MarkdownRenderer();

  private final DefaultListModel<Note> listModel = new DefaultListModel<>();
  private final JList<Note> noteList = new JList<>(listModel);
  private final JTextField searchField = new JTextField(16);
  private final JToggleButton trashToggle = new JToggleButton("Trash View");
  private final JToggleButton previewToggle = new JToggleButton("Markdown Preview", true);

  private final JTextField titleField = new JTextField(24);
  private final JTextField tagsField = new JTextField(20);
  private final JCheckBox pinCheck = new JCheckBox("Pinned");
  private final JTextArea bodyArea = new JTextArea();
  private final JEditorPane previewPane = new JEditorPane("text/html", "");
  private final JScrollPane previewScroll = new JScrollPane(previewPane);
  private final JLabel statusLabel = new JLabel("Ready");

  private final JButton trashOrRestoreBtn = new JButton("Move to Trash");
  private final JButton purgeBtn = new JButton("Delete Permanently");

  private boolean suppressingEditorEvents;

  /** Constructs the Swing frame wired to {@code repository} and debounced autosave. */
  public NotesFrame(NoteRepository repository, Scheduler scheduler) {
    super("Notes Saver");
    this.repository = Objects.requireNonNull(repository, "repository must not be null");
    this.scheduler = Objects.requireNonNull(scheduler, "scheduler must not be null");
    this.model = new NotesModel(repository, scheduler, Duration.ofSeconds(1));
    this.model.setOnSavedCallback(
        () ->
            SwingUtilities.invokeLater(
                () -> {
                  statusLabel.setText("Autosaved cleanly");
                  refreshListPreservingSelection();
                }));

    setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
    setPreferredSize(new Dimension(1080, 640));
    setLayout(new BorderLayout(6, 6));

    buildToolbar();
    buildWorkspace();
    buildStatusBar();

    addWindowListener(
        new WindowAdapter() {
          @Override
          public void windowClosing(WindowEvent e) {
            attemptWindowClose();
          }
        });

    refreshList();
    if (!listModel.isEmpty()) {
      noteList.setSelectedIndex(0);
    }
    pack();
    setLocationRelativeTo(null);
  }

  /** Reloads notes from SQLite matching current search query and Active/Trash mode. */
  public void refreshList() {
    boolean trashMode = trashToggle.isSelected();
    List<Note> items = repository.search(searchField.getText(), trashMode);
    suppressingEditorEvents = true;
    try {
      listModel.clear();
      for (Note n : items) {
        listModel.addElement(n);
      }
      trashOrRestoreBtn.setText(trashMode ? "Restore Note" : "Move to Trash");
      purgeBtn.setVisible(trashMode);
    } finally {
      suppressingEditorEvents = false;
    }
  }

  /** Returns number of notes currently displayed in the sidebar list. */
  public int displayedNoteCount() {
    return listModel.size();
  }

  /** Returns rendered HTML currently loaded in the Markdown preview pane. */
  public String previewHtmlText() {
    return previewPane.getText();
  }

  /** Sets the search box text programmatically (also triggers filtering). */
  public void setSearchText(String text) {
    searchField.setText(text == null ? "" : text);
    refreshList();
  }

  private void buildToolbar() {
    JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 6));
    bar.setBorder(BorderFactory.createEmptyBorder(4, 8, 0, 8));

    JButton newBtn = new JButton("New Note");
    newBtn.addActionListener(e -> onNewNote());
    JButton saveBtn = new JButton("Save Now");
    saveBtn.addActionListener(e -> onSaveNow());
    trashOrRestoreBtn.addActionListener(e -> onTrashOrRestore());
    purgeBtn.addActionListener(e -> onPurgePermanent());
    JButton exportMdBtn = new JButton("Export .md");
    exportMdBtn.addActionListener(e -> onExport(true));
    JButton exportTxtBtn = new JButton("Export .txt");
    exportTxtBtn.addActionListener(e -> onExport(false));
    JButton backupBtn = new JButton("Backup DB");
    backupBtn.addActionListener(e -> onBackupDatabase());

    trashToggle.addActionListener(e -> refreshList());
    previewToggle.addActionListener(
        e -> {
          previewScroll.setVisible(previewToggle.isSelected());
          revalidate();
        });

    bar.add(new JLabel("Search:"));
    bar.add(searchField);
    bar.add(trashToggle);
    bar.add(newBtn);
    bar.add(saveBtn);
    bar.add(trashOrRestoreBtn);
    bar.add(purgeBtn);
    bar.add(previewToggle);
    bar.add(exportMdBtn);
    bar.add(exportTxtBtn);
    bar.add(backupBtn);

    searchField
        .getDocument()
        .addDocumentListener(
            new DocumentListener() {
              @Override
              public void insertUpdate(DocumentEvent e) {
                refreshList();
              }

              @Override
              public void removeUpdate(DocumentEvent e) {
                refreshList();
              }

              @Override
              public void changedUpdate(DocumentEvent e) {
                refreshList();
              }
            });

    add(bar, BorderLayout.NORTH);
  }

  private void buildWorkspace() {
    noteList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
    noteList.setCellRenderer(new NoteCellRenderer());
    noteList.addListSelectionListener(
        e -> {
          if (!e.getValueIsAdjusting() && !suppressingEditorEvents) {
            onSelectNote(noteList.getSelectedValue());
          }
        });
    JScrollPane listScroll = new JScrollPane(noteList);
    listScroll.setPreferredSize(new Dimension(260, 500));

    JPanel metaBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
    metaBar.add(new JLabel("Title:"));
    metaBar.add(titleField);
    metaBar.add(new JLabel("Tags:"));
    metaBar.add(tagsField);
    metaBar.add(pinCheck);

    bodyArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 14));
    bodyArea.setLineWrap(true);
    bodyArea.setWrapStyleWord(true);
    previewPane.setEditable(false);

    JSplitPane editorPreviewSplit =
        new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, new JScrollPane(bodyArea), previewScroll);
    editorPreviewSplit.setResizeWeight(0.5);

    JPanel rightPanel = new JPanel(new BorderLayout(4, 4));
    rightPanel.add(metaBar, BorderLayout.NORTH);
    rightPanel.add(editorPreviewSplit, BorderLayout.CENTER);

    JSplitPane mainSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, listScroll, rightPanel);
    mainSplit.setDividerLocation(270);
    add(mainSplit, BorderLayout.CENTER);

    wireEditorListeners();
  }

  private void buildStatusBar() {
    JPanel bottom = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 4));
    bottom.add(statusLabel);
    String ftsNotice =
        repository.isFts5Enabled() ? "Search Engine: SQLite FTS5" : "Search Engine: SQL LIKE";
    bottom.add(new JLabel(" | " + ftsNotice));
    add(bottom, BorderLayout.SOUTH);
  }

  private void wireEditorListeners() {
    final DocumentListener editListener =
        new DocumentListener() {
          @Override
          public void insertUpdate(DocumentEvent e) {
            onEditorChanged();
          }

          @Override
          public void removeUpdate(DocumentEvent e) {
            onEditorChanged();
          }

          @Override
          public void changedUpdate(DocumentEvent e) {
            onEditorChanged();
          }
        };
    titleField.getDocument().addDocumentListener(editListener);
    tagsField.getDocument().addDocumentListener(editListener);
    bodyArea.getDocument().addDocumentListener(editListener);
    pinCheck.addActionListener(e -> onEditorChanged());
  }

  private void onEditorChanged() {
    if (suppressingEditorEvents) {
      return;
    }
    updateMarkdownPreview();
    model.editDraft(
        titleField.getText(), bodyArea.getText(), tagsField.getText(), pinCheck.isSelected());
    statusLabel.setText("Unsaved changes (autosave pending...)");
  }

  private void updateMarkdownPreview() {
    String html = markdownRenderer.renderToSafeHtml(titleField.getText(), bodyArea.getText());
    previewPane.setText(html);
    previewPane.setCaretPosition(0);
  }

  private void onSelectNote(Note selected) {
    if (selected == null) {
      return;
    }
    if (model.isDirty() && !Objects.equals(model.activeNoteId(), selected.id())) {
      model.saveNow();
      refreshListPreservingSelection();
    }
    suppressingEditorEvents = true;
    try {
      model.loadNote(selected);
      titleField.setText(selected.title());
      tagsField.setText(TagParser.join(selected.tags()));
      pinCheck.setSelected(selected.pinned());
      bodyArea.setText(selected.body());
      updateMarkdownPreview();
      statusLabel.setText("Loaded #" + selected.id());
    } finally {
      suppressingEditorEvents = false;
    }
  }

  private void onNewNote() {
    if (trashToggle.isSelected()) {
      trashToggle.setSelected(false);
    }
    try {
      if (model.isDirty()) {
        model.saveNow();
      }
      Note created = model.createNewNote("Untitled Note");
      refreshList();
      selectById(created.id());
      statusLabel.setText("Created new note #" + created.id());
    } catch (NotesException ex) {
      showError(ex.getMessage());
    }
  }

  private void onSaveNow() {
    try {
      model.saveNow();
      refreshListPreservingSelection();
      statusLabel.setText("Saved");
    } catch (NotesException ex) {
      showError(ex.getMessage());
    }
  }

  private void onTrashOrRestore() {
    Note selected = noteList.getSelectedValue();
    if (selected == null) {
      showError("Select a note first.");
      return;
    }
    if (trashToggle.isSelected()) {
      repository.restoreFromTrash(selected.id());
      statusLabel.setText("Restored note #" + selected.id());
    } else {
      repository.moveToTrash(selected.id());
      statusLabel.setText("Moved note #" + selected.id() + " to Trash");
    }
    clearEditorIfDeleted();
    refreshList();
  }

  private void onPurgePermanent() {
    Note selected = noteList.getSelectedValue();
    if (selected == null) {
      showError("Select a trashed note to delete forever.");
      return;
    }
    int confirm =
        JOptionPane.showConfirmDialog(
            this,
            "Permanently delete \"" + selected.title() + "\"?",
            "Confirm Permanent Delete",
            JOptionPane.YES_NO_OPTION);
    if (confirm == JOptionPane.YES_OPTION) {
      repository.purge(selected.id());
      clearEditorIfDeleted();
      refreshList();
    }
  }

  private void onExport(boolean markdown) {
    Note selected = noteList.getSelectedValue();
    if (selected == null) {
      showError("Select a saved note to export.");
      return;
    }
    JFileChooser chooser = new JFileChooser();
    if (chooser.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
      Path target = chooser.getSelectedFile().toPath();
      try {
        NotesModel.exportNote(selected, target, markdown);
        statusLabel.setText("Exported to " + target.getFileName());
      } catch (NotesException ex) {
        showError(ex.getMessage());
      }
    }
  }

  private void onBackupDatabase() {
    JFileChooser chooser = new JFileChooser();
    if (chooser.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
      Path backup = chooser.getSelectedFile().toPath();
      try {
        repository.backupTo(backup);
        statusLabel.setText("Backed up DB to " + backup.getFileName());
      } catch (NotesException ex) {
        showError(ex.getMessage());
      }
    }
  }

  private void attemptWindowClose() {
    try {
      boolean allowed =
          model.attemptClose(
              () -> {
                int opt =
                    JOptionPane.showConfirmDialog(
                        this,
                        "You have unsaved changes. Save before closing?",
                        "Unsaved Edits",
                        JOptionPane.YES_NO_CANCEL_OPTION,
                        JOptionPane.WARNING_MESSAGE);
                return switch (opt) {
                  case JOptionPane.YES_OPTION -> NotesModel.CloseDecision.SAVE;
                  case JOptionPane.NO_OPTION -> NotesModel.CloseDecision.DISCARD;
                  default -> NotesModel.CloseDecision.CANCEL;
                };
              });
      if (allowed) {
        dispose();
      }
    } catch (NotesException ex) {
      showError(ex.getMessage());
    }
  }

  private void refreshListPreservingSelection() {
    Long id = model.activeNoteId();
    refreshList();
    if (id != null) {
      selectById(id);
    }
  }

  private void selectById(long noteId) {
    suppressingEditorEvents = true;
    try {
      for (int i = 0; i < listModel.size(); i++) {
        if (listModel.get(i).id() == noteId) {
          noteList.setSelectedIndex(i);
          return;
        }
      }
    } finally {
      suppressingEditorEvents = false;
    }
  }

  private void clearEditorIfDeleted() {
    suppressingEditorEvents = true;
    try {
      titleField.setText("");
      tagsField.setText("");
      pinCheck.setSelected(false);
      bodyArea.setText("");
      previewPane.setText("");
    } finally {
      suppressingEditorEvents = false;
    }
  }

  private void showError(String message) {
    JOptionPane.showMessageDialog(this, message, "Notes Error", JOptionPane.ERROR_MESSAGE);
  }

  private static final class NoteCellRenderer extends DefaultListCellRenderer {
    private static final long serialVersionUID = 1L;

    @Override
    public Component getListCellRendererComponent(
        JList<?> list, Object value, int index, boolean isSelected, boolean cellHasFocus) {
      String text = "";
      if (value instanceof Note n) {
        String pin = n.pinned() ? "[PIN] " : "";
        String ts = TS_FMT.format(n.updatedAtUtc());
        text = pin + n.title() + " (" + ts + " UTC)";
      }
      return super.getListCellRendererComponent(list, text, index, isSelected, cellHasFocus);
    }
  }
}
