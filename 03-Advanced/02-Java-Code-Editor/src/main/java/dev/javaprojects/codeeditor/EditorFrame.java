package dev.javaprojects.codeeditor;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.Serial;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTabbedPane;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;

/**
 * Tabbed desktop code editor window coordinating {@link EditorTab} buffers, Find/Replace toolbar,
 * recent files, light/dark themes, external file reload alerts, and session restore.
 */
public final class EditorFrame extends JFrame {
  @Serial private static final long serialVersionUID = 1L;

  private final transient List<LanguageDefinition> languages;
  private final transient Settings settingsRepo;
  private final transient FileWatcherService watcher;
  private final JTabbedPane tabbedPane = new JTabbedPane();
  private final transient List<EditorTab> tabs = new ArrayList<>();
  private final JLabel statusBar = new JLabel("Ready");
  private final JMenu recentMenu = new JMenu("Recent Files");
  private final JComboBox<String> languagePicker = new JComboBox<>();

  private transient Settings.State currentState;
  private transient ThemePalette currentTheme;

  /** Constructs the editor window and restores recent/open tabs from {@code settingsRepo}. */
  public EditorFrame(Settings settingsRepo) {
    super("Java Code Editor");
    this.settingsRepo = Objects.requireNonNull(settingsRepo, "settingsRepo");
    this.languages = LanguageDefinition.loadBundledAll();
    this.currentState = settingsRepo.loadOrDefault();
    this.currentTheme = ThemePalette.loadBundled(currentState.themeName());
    this.watcher =
        new FileWatcherService(
            changedPath ->
                SwingUtilities.invokeLater(() -> handleExternalModification(changedPath)));

    setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
    setPreferredSize(new Dimension(1120, 740));

    setJMenuBar(buildMenuBar());
    final JPanel root = new JPanel(new BorderLayout(4, 4));
    root.add(buildToolbar(), BorderLayout.NORTH);
    root.add(tabbedPane, BorderLayout.CENTER);
    root.add(statusBar, BorderLayout.SOUTH);
    statusBar.setBorder(BorderFactory.createEmptyBorder(3, 8, 3, 8));
    setContentPane(root);

    tabbedPane.addChangeListener(e -> updateStatusAndPickers());
    bindShortcuts(root);

    addWindowListener(
        new WindowAdapter() {
          @Override
          public void windowClosing(WindowEvent event) {
            attemptWindowClose();
          }
        });

    restorePreviousTabs();
    refreshRecentMenu();
    pack();
    setLocationRelativeTo(null);
  }

  private JMenuBar buildMenuBar() {
    final JMenuBar bar = new JMenuBar();
    final JMenu fileMenu = new JMenu("File");
    final JMenuItem newItem = new JMenuItem("New Tab");
    newItem.addActionListener(e -> openUntitledTab());
    final JMenuItem openItem = new JMenuItem("Open...");
    openItem.addActionListener(e -> showOpenDialog());
    final JMenuItem saveItem = new JMenuItem("Save");
    saveItem.addActionListener(e -> saveCurrentTab(false));
    final JMenuItem saveAsItem = new JMenuItem("Save As...");
    saveAsItem.addActionListener(e -> saveCurrentTab(true));
    final JMenuItem closeItem = new JMenuItem("Close Tab");
    closeItem.addActionListener(e -> closeTabAt(tabbedPane.getSelectedIndex()));

    fileMenu.add(newItem);
    fileMenu.add(openItem);
    fileMenu.add(recentMenu);
    fileMenu.addSeparator();
    fileMenu.add(saveItem);
    fileMenu.add(saveAsItem);
    fileMenu.add(closeItem);

    final JMenu editMenu = new JMenu("Edit");
    final JMenuItem undoItem = new JMenuItem("Undo");
    undoItem.addActionListener(e -> performUndo());
    final JMenuItem redoItem = new JMenuItem("Redo");
    redoItem.addActionListener(e -> performRedo());
    final JMenuItem commentItem = new JMenuItem("Toggle Line Comment (Ctrl+/)");
    commentItem.addActionListener(e -> toggleCommentOnActive());
    final JMenuItem findItem = new JMenuItem("Find / Replace (Ctrl+F)");
    findItem.addActionListener(e -> showFindReplaceDialog());
    final JMenuItem gotoItem = new JMenuItem("Go to Line (Ctrl+G)");
    gotoItem.addActionListener(e -> promptGoToLine());
    editMenu.add(undoItem);
    editMenu.add(redoItem);
    editMenu.addSeparator();
    editMenu.add(commentItem);
    editMenu.add(findItem);
    editMenu.add(gotoItem);

    final JMenu viewMenu = new JMenu("View");
    final JMenuItem toggleTheme = new JMenuItem("Toggle Light / Dark Theme");
    toggleTheme.addActionListener(e -> toggleTheme());
    final JMenuItem zoomIn = new JMenuItem("Zoom In (Ctrl+=)");
    zoomIn.addActionListener(e -> adjustFontSize(2));
    final JMenuItem zoomOut = new JMenuItem("Zoom Out (Ctrl+-)");
    zoomOut.addActionListener(e -> adjustFontSize(-2));
    viewMenu.add(toggleTheme);
    viewMenu.add(zoomIn);
    viewMenu.add(zoomOut);

    bar.add(fileMenu);
    bar.add(editMenu);
    bar.add(viewMenu);
    return bar;
  }

  private JPanel buildToolbar() {
    final JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
    for (LanguageDefinition lang : languages) {
      languagePicker.addItem(lang.name());
    }
    languagePicker.addActionListener(
        e -> {
          EditorTab active = activeTab();
          if (active != null && languagePicker.getSelectedIndex() >= 0) {
            LanguageDefinition chosen = languages.get(languagePicker.getSelectedIndex());
            if (!chosen.equals(active.language())) {
              active.setLanguage(chosen);
              updateStatusAndPickers();
            }
          }
        });
    bar.add(new JLabel("Syntax:"));
    bar.add(languagePicker);
    return bar;
  }

  private void bindShortcuts(JComponent root) {
    var im = root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);
    var am = root.getActionMap();
    im.put(KeyStroke.getKeyStroke(KeyEvent.VK_SLASH, KeyEvent.CTRL_DOWN_MASK), "toggleComment");
    am.put(
        "toggleComment",
        new AbstractAction() {
          @Serial private static final long serialVersionUID = 1L;

          @Override
          public void actionPerformed(ActionEvent e) {
            toggleCommentOnActive();
          }
        });
    im.put(KeyStroke.getKeyStroke(KeyEvent.VK_F, KeyEvent.CTRL_DOWN_MASK), "findDialog");
    am.put(
        "findDialog",
        new AbstractAction() {
          @Serial private static final long serialVersionUID = 1L;

          @Override
          public void actionPerformed(ActionEvent e) {
            showFindReplaceDialog();
          }
        });
    im.put(KeyStroke.getKeyStroke(KeyEvent.VK_G, KeyEvent.CTRL_DOWN_MASK), "gotoLine");
    am.put(
        "gotoLine",
        new AbstractAction() {
          @Serial private static final long serialVersionUID = 1L;

          @Override
          public void actionPerformed(ActionEvent e) {
            promptGoToLine();
          }
        });
    im.put(KeyStroke.getKeyStroke(KeyEvent.VK_S, KeyEvent.CTRL_DOWN_MASK), "saveFile");
    am.put(
        "saveFile",
        new AbstractAction() {
          @Serial private static final long serialVersionUID = 1L;

          @Override
          public void actionPerformed(ActionEvent e) {
            saveCurrentTab(false);
          }
        });
  }

  void openUntitledTab() {
    EditorTab tab =
        new EditorTab(
            null,
            "",
            false,
            DocumentIO.EolStyle.LF,
            languages.get(0),
            currentTheme,
            currentState.fontSize(),
            this::updateStatusAndPickers);
    tabs.add(tab);
    tabbedPane.addTab(tab.displayTitle(), tab.scrollPane());
    tabbedPane.setSelectedIndex(tabs.size() - 1);
    updateStatusAndPickers();
  }

  /** Opens an existing file cleanly into an active tab or selects it if already open. */
  public void openFile(Path path) {
    Path normalized = path.toAbsolutePath().normalize();
    for (int index = 0; index < tabs.size(); index++) {
      if (normalized.equals(tabs.get(index).filePath())) {
        tabbedPane.setSelectedIndex(index);
        return;
      }
    }
    DocumentIO.LoadedDocument loaded = DocumentIO.load(normalized);
    LanguageDefinition lang = LanguageDefinition.detectForFile(normalized, languages);
    EditorTab tab =
        new EditorTab(
            normalized,
            loaded.text(),
            loaded.hasUtf8Bom(),
            loaded.eolStyle(),
            lang,
            currentTheme,
            currentState.fontSize(),
            this::updateStatusAndPickers);
    tabs.add(tab);
    tabbedPane.addTab(tab.displayTitle(), tab.scrollPane());
    tabbedPane.setSelectedIndex(tabs.size() - 1);
    watcher.watchParentOf(normalized);
    currentState = currentState.withRecentFile(normalized);
    refreshRecentMenu();
    updateStatusAndPickers();
  }

  private void showOpenDialog() {
    JFileChooser chooser = new JFileChooser();
    if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
      openFile(chooser.getSelectedFile().toPath());
    }
  }

  private boolean saveCurrentTab(boolean forceSaveAs) {
    EditorTab active = activeTab();
    if (active == null) {
      return true;
    }
    Path target = active.filePath();
    if (forceSaveAs || target == null) {
      JFileChooser chooser = new JFileChooser();
      if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
        return false;
      }
      target = chooser.getSelectedFile().toPath();
    }
    DocumentIO.save(target, active.currentText(), active.hasUtf8Bom(), active.eolStyle());
    active.markSaved(target);
    watcher.watchParentOf(target);
    currentState = currentState.withRecentFile(target);
    refreshRecentMenu();
    updateStatusAndPickers();
    return true;
  }

  private boolean closeTabAt(int idx) {
    if (idx < 0 || idx >= tabs.size()) {
      return true;
    }
    EditorTab tab = tabs.get(idx);
    if (tab.isDirty()) {
      int choice =
          JOptionPane.showConfirmDialog(
              this,
              "Save changes to '" + tab.displayTitle() + "' before closing?",
              "Unsaved Changes",
              JOptionPane.YES_NO_CANCEL_OPTION);
      if (choice == JOptionPane.CANCEL_OPTION) {
        return false;
      }
      if (choice == JOptionPane.YES_OPTION) {
        tabbedPane.setSelectedIndex(idx);
        if (!saveCurrentTab(false)) {
          return false;
        }
      }
    }
    tabs.remove(idx);
    tabbedPane.removeTabAt(idx);
    if (tabs.isEmpty()) {
      openUntitledTab();
    }
    return true;
  }

  private void showFindReplaceDialog() {
    EditorTab active = activeTab();
    if (active == null) {
      return;
    }
    JTextField findField = new JTextField(20);
    JTextField replaceField = new JTextField(20);
    JCheckBox regexCheck = new JCheckBox("Regex");
    JCheckBox caseCheck = new JCheckBox("Match case");
    JCheckBox wholeCheck = new JCheckBox("Whole word");
    JPanel panel = new JPanel(new java.awt.GridLayout(0, 2, 6, 6));
    panel.add(new JLabel("Find:"));
    panel.add(findField);
    panel.add(new JLabel("Replace:"));
    panel.add(replaceField);
    panel.add(regexCheck);
    panel.add(caseCheck);
    panel.add(wholeCheck);

    Object[] options = {"Find Next", "Replace All", "Close"};
    int picked =
        JOptionPane.showOptionDialog(
            this,
            panel,
            "Find & Replace",
            JOptionPane.DEFAULT_OPTION,
            JOptionPane.PLAIN_MESSAGE,
            null,
            options,
            options[0]);
    if (picked < 0 || picked == 2) {
      return;
    }
    try {
      String text = active.currentText();
      if (picked == 0) {
        List<FindEngine.Match> matches =
            FindEngine.findAll(
                text,
                findField.getText(),
                regexCheck.isSelected(),
                caseCheck.isSelected(),
                wholeCheck.isSelected());
        if (matches.isEmpty()) {
          statusBar.setText("No matches found.");
        } else {
          int caret = active.textPane().getCaretPosition();
          FindEngine.Match chosen =
              matches.stream()
                  .filter(m -> m.start() >= caret)
                  .findFirst()
                  .orElse(matches.get(0));
          active.textPane().select(chosen.start(), chosen.end());
          statusBar.setText("Matched (" + matches.size() + " total).");
        }
      } else if (picked == 1) {
        FindEngine.ReplaceResult result =
            FindEngine.replaceAll(
                text,
                findField.getText(),
                replaceField.getText(),
                regexCheck.isSelected(),
                caseCheck.isSelected(),
                wholeCheck.isSelected());
        active.replaceEntireText(result.text());
        statusBar.setText("Replaced " + result.replacementCount() + " occurrence(s).");
      }
    } catch (EditorException ex) {
      JOptionPane.showMessageDialog(
          this, ex.getMessage(), "Find / Replace Error", JOptionPane.WARNING_MESSAGE);
    }
  }

  private void promptGoToLine() {
    EditorTab active = activeTab();
    if (active == null) {
      return;
    }
    String raw = JOptionPane.showInputDialog(this, "Line number:");
    if (raw == null || raw.isBlank()) {
      return;
    }
    try {
      active.goToLine(Integer.parseInt(raw.trim()));
    } catch (NumberFormatException ex) {
      statusBar.setText("Invalid line number: " + raw);
    }
  }

  private void performUndo() {
    EditorTab active = activeTab();
    if (active != null && active.undoManager().canUndo()) {
      active.undoManager().undo();
    }
  }

  private void performRedo() {
    EditorTab active = activeTab();
    if (active != null && active.undoManager().canRedo()) {
      active.undoManager().redo();
    }
  }

  private void toggleCommentOnActive() {
    EditorTab active = activeTab();
    if (active != null) {
      active.toggleCommentAtSelection();
    }
  }

  private void toggleTheme() {
    String next = "dark".equalsIgnoreCase(currentTheme.name()) ? "light" : "dark";
    currentTheme = ThemePalette.loadBundled(next);
    currentState =
        new Settings.State(
            next,
            currentState.fontSize(),
            tabbedPane.getSelectedIndex(),
            currentState.openTabs(),
            currentState.recentFiles());
    for (EditorTab tab : tabs) {
      tab.applyTheme(currentTheme, currentState.fontSize());
    }
  }

  private void adjustFontSize(int delta) {
    int nextSize = Math.max(9, Math.min(36, currentState.fontSize() + delta));
    currentState =
        new Settings.State(
            currentState.themeName(),
            nextSize,
            tabbedPane.getSelectedIndex(),
            currentState.openTabs(),
            currentState.recentFiles());
    for (EditorTab tab : tabs) {
      tab.applyTheme(currentTheme, nextSize);
    }
  }

  private void handleExternalModification(Path modifiedPath) {
    for (EditorTab tab : tabs) {
      if (modifiedPath.equals(tab.filePath())) {
        if (tab.consumeSaveModFlag()) {
          continue;
        }
        int choice =
            JOptionPane.showConfirmDialog(
                this,
                "File changed on disk:\n" + modifiedPath + "\nReload external version?",
                "External File Change",
                JOptionPane.YES_NO_OPTION);
        if (choice == JOptionPane.YES_OPTION) {
          DocumentIO.LoadedDocument reloaded = DocumentIO.load(modifiedPath);
          tab.replaceEntireText(reloaded.text());
          tab.markSaved(modifiedPath);
          updateStatusAndPickers();
        }
      }
    }
  }

  private void restorePreviousTabs() {
    for (String openPath : currentState.openTabs()) {
      Path candidate = Path.of(openPath);
      if (Files.isRegularFile(candidate)) {
        try {
          openFile(candidate);
        } catch (EditorException ignored) {
          // Ignore disappeared previous session paths cleanly.
        }
      }
    }
    if (tabs.isEmpty()) {
      openUntitledTab();
    } else if (currentState.activeTabIndex() >= 0
        && currentState.activeTabIndex() < tabs.size()) {
      tabbedPane.setSelectedIndex(currentState.activeTabIndex());
    }
  }

  private void refreshRecentMenu() {
    recentMenu.removeAll();
    if (currentState.recentFiles().isEmpty()) {
      JMenuItem empty = new JMenuItem("(No recent files)");
      empty.setEnabled(false);
      recentMenu.add(empty);
      return;
    }
    for (String recent : currentState.recentFiles()) {
      JMenuItem item = new JMenuItem(recent);
      item.addActionListener(e -> openFile(Path.of(recent)));
      recentMenu.add(item);
    }
  }

  private void updateStatusAndPickers() {
    for (int index = 0; index < tabs.size(); index++) {
      tabbedPane.setTitleAt(index, tabs.get(index).displayTitle());
    }
    EditorTab active = activeTab();
    if (active != null) {
      languagePicker.setSelectedItem(active.language().name());
      statusBar.setText(active.cursorStatus());
    }
  }

  private void attemptWindowClose() {
    for (int index = tabs.size() - 1; index >= 0; index--) {
      if (tabs.get(index).isDirty()) {
        tabbedPane.setSelectedIndex(index);
        if (!closeTabAt(index)) {
          return;
        }
      }
    }
    List<String> openPaths =
        tabs.stream()
            .map(EditorTab::filePath)
            .filter(Objects::nonNull)
            .map(Path::toString)
            .toList();
    settingsRepo.save(
        new Settings.State(
            currentTheme.name(),
            currentState.fontSize(),
            Math.max(0, tabbedPane.getSelectedIndex()),
            openPaths,
            currentState.recentFiles()));
    watcher.close();
    dispose();
  }

  private EditorTab activeTab() {
    int idx = tabbedPane.getSelectedIndex();
    return idx >= 0 && idx < tabs.size() ? tabs.get(idx) : null;
  }

  int tabCount() {
    return tabs.size();
  }

  void disposeForTest() {
    watcher.close();
    dispose();
  }
}
