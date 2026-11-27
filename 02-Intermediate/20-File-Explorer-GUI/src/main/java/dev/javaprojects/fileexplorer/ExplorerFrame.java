package dev.javaprojects.fileexplorer;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.Serial;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JTree;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.event.TreeExpansionEvent;
import javax.swing.event.TreeWillExpandListener;
import javax.swing.table.TableRowSorter;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;

/**
 * Thin Swing file explorer providing a lazy-loaded folder tree, sortable details table, navigation
 * history/breadcrumbs, background copy/move/search with cancellation, and collision prompts.
 */
public final class ExplorerFrame extends JFrame {
  @Serial private static final long serialVersionUID = 1L;

  private final transient NavigationHistory history;
  private final FileTableModel tableModel = new FileTableModel();
  private final JTable fileTable = new JTable(tableModel);
  private final transient TableRowSorter<FileTableModel> sorter = new TableRowSorter<>(tableModel);

  private final JButton backButton = new JButton("Back");
  private final JButton forwardButton = new JButton("Forward");
  private final JButton upButton = new JButton("Up");
  private final JTextField pathBar = new JTextField();
  private final JPanel breadcrumbPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
  private final JCheckBox hiddenCheck = new JCheckBox("Show Hidden");
  private final JTextField searchField = new JTextField(16);
  private final JButton searchButton = new JButton("Search");
  private final JButton cancelTaskButton = new JButton("Cancel Task");
  private final JProgressBar progressBar = new JProgressBar();
  private final JLabel statusLabel = new JLabel("Ready");

  private final DefaultTreeModel treeModel;
  private final JTree folderTree;

  private transient SearchTask activeSearch;
  private transient AtomicBoolean activeTransferCancel;

  /** Constructs a Swing file explorer rooted at {@code initialDir}. */
  public ExplorerFrame(Path initialDir) {
    super("File Explorer GUI");
    Path startDir = Objects.requireNonNull(initialDir, "initialDir").toAbsolutePath().normalize();
    this.history = new NavigationHistory(startDir);
    this.treeModel = FolderTreeModel.createRootModel(startDir, false);
    this.folderTree = new JTree(treeModel);

    setDefaultCloseOperation(DISPOSE_ON_CLOSE);
    setPreferredSize(new Dimension(1080, 680));

    final JPanel root = new JPanel(new BorderLayout(8, 8));
    root.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
    root.add(buildTopChrome(), BorderLayout.NORTH);
    root.add(buildCenterSplit(), BorderLayout.CENTER);
    root.add(buildBottomStatus(), BorderLayout.SOUTH);
    setContentPane(root);

    navigateTo(startDir, false);
    pack();
    setLocationRelativeTo(null);
  }

  private JPanel buildTopChrome() {
    final JPanel north = new JPanel(new GridBagLayout());
    final GridBagConstraints gbc = new GridBagConstraints();
    gbc.insets = new Insets(2, 3, 2, 3);
    gbc.fill = GridBagConstraints.HORIZONTAL;

    final JPanel navRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
    backButton.addActionListener(e -> navigateTo(history.back(), false));
    forwardButton.addActionListener(e -> navigateTo(history.forward(), false));
    upButton.addActionListener(e -> navigateTo(history.up(), false));
    final JButton refreshBtn = new JButton("Refresh");
    refreshBtn.addActionListener(e -> refreshDirectory());
    hiddenCheck.addActionListener(e -> refreshAll());
    navRow.add(backButton);
    navRow.add(forwardButton);
    navRow.add(upButton);
    navRow.add(refreshBtn);
    navRow.add(hiddenCheck);

    gbc.gridx = 0;
    gbc.gridy = 0;
    gbc.weightx = 0.0;
    north.add(navRow, gbc);

    pathBar.addActionListener(
        e -> {
          Path entered = Path.of(pathBar.getText().trim());
          if (Files.isDirectory(entered)) {
            navigateTo(entered, true);
          } else {
            JOptionPane.showMessageDialog(
                this, "Directory does not exist: " + entered, "Invalid Path",
                JOptionPane.WARNING_MESSAGE);
          }
        });
    gbc.gridx = 1;
    gbc.weightx = 1.0;
    north.add(pathBar, gbc);

    final JPanel searchRow = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
    searchButton.addActionListener(e -> startSearch());
    cancelTaskButton.setEnabled(false);
    cancelTaskButton.addActionListener(e -> cancelRunningTask());
    searchRow.add(searchField);
    searchRow.add(searchButton);
    searchRow.add(cancelTaskButton);
    gbc.gridx = 2;
    gbc.weightx = 0.0;
    north.add(searchRow, gbc);

    final JPanel actionBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
    final JButton newFolderBtn = new JButton("New Folder");
    newFolderBtn.addActionListener(e -> createNewFolder());
    final JButton newFileBtn = new JButton("New File");
    newFileBtn.addActionListener(e -> createNewFile());
    final JButton copyBtn = new JButton("Copy To...");
    copyBtn.addActionListener(e -> copyOrMoveSelected(false));
    final JButton moveBtn = new JButton("Move To...");
    moveBtn.addActionListener(e -> copyOrMoveSelected(true));
    final JButton renameBtn = new JButton("Rename");
    renameBtn.addActionListener(e -> renameSelected());
    final JButton deleteBtn = new JButton("Delete");
    deleteBtn.addActionListener(e -> deleteSelected());
    final JButton propsBtn = new JButton("Properties");
    propsBtn.addActionListener(e -> showPropertiesSelected());

    actionBar.add(newFolderBtn);
    actionBar.add(newFileBtn);
    actionBar.add(copyBtn);
    actionBar.add(moveBtn);
    actionBar.add(renameBtn);
    actionBar.add(deleteBtn);
    actionBar.add(propsBtn);

    gbc.gridx = 0;
    gbc.gridy = 1;
    gbc.gridwidth = 3;
    gbc.weightx = 1.0;
    north.add(breadcrumbPanel, gbc);

    gbc.gridy = 2;
    north.add(actionBar, gbc);
    return north;
  }

  private JSplitPane buildCenterSplit() {
    folderTree.addTreeWillExpandListener(
        new TreeWillExpandListener() {
          @Override
          public void treeWillExpand(TreeExpansionEvent event) {
            if (event.getPath().getLastPathComponent() instanceof DefaultMutableTreeNode node
                && FolderTreeModel.needsLazyLoad(node)) {
              FolderTreeModel.loadChildren(node, hiddenCheck.isSelected());
              treeModel.nodeStructureChanged(node);
            }
          }

          @Override
          public void treeWillCollapse(TreeExpansionEvent event) {}
        });
    folderTree.addTreeSelectionListener(
        e -> {
          if (folderTree.getLastSelectedPathComponent() instanceof DefaultMutableTreeNode node
              && node.getUserObject() instanceof FolderTreeModel.NodeRef ref) {
            navigateTo(ref.path(), true);
          }
        });

    fileTable.setRowSorter(sorter);
    fileTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
    fileTable.addMouseListener(
        new MouseAdapter() {
          @Override
          public void mouseClicked(MouseEvent event) {
            if (event.getClickCount() == 2) {
              FileOps.FileEntry entry = selectedEntry();
              if (entry != null && entry.directory()) {
                navigateTo(entry.path(), true);
              }
            }
          }
        });

    final JSplitPane split =
        new JSplitPane(
            JSplitPane.HORIZONTAL_SPLIT,
            new JScrollPane(folderTree),
            new JScrollPane(fileTable));
    split.setDividerLocation(260);
    return split;
  }

  private JPanel buildBottomStatus() {
    final JPanel bottom = new JPanel(new BorderLayout(8, 0));
    progressBar.setPreferredSize(new Dimension(220, 18));
    bottom.add(statusLabel, BorderLayout.CENTER);
    bottom.add(progressBar, BorderLayout.EAST);
    return bottom;
  }

  private void navigateTo(Path target, boolean recordVisit) {
    try {
      List<FileOps.FileEntry> entries = FileOps.listDirectory(target, hiddenCheck.isSelected());
      if (recordVisit) {
        history.visit(target);
      }
      tableModel.setEntries(entries);
      pathBar.setText(history.current().toString());
      rebuildBreadcrumbs(history.current());
      backButton.setEnabled(history.canGoBack());
      forwardButton.setEnabled(history.canGoForward());
      upButton.setEnabled(history.canGoUp());
      statusLabel.setText(entries.size() + " item(s) in " + history.current());
    } catch (ExplorerException ex) {
      JOptionPane.showMessageDialog(
          this, ex.getMessage(), "Navigation Error", JOptionPane.ERROR_MESSAGE);
    }
  }

  private void rebuildBreadcrumbs(Path dir) {
    breadcrumbPanel.removeAll();
    final JButton rootBtn =
        new JButton(dir.getRoot() == null ? "/" : dir.getRoot().toString());
    if (dir.getRoot() != null) {
      final Path rootPath = dir.getRoot();
      rootBtn.addActionListener(e -> navigateTo(rootPath, true));
    }
    breadcrumbPanel.add(rootBtn);
    Path cursor = dir.getRoot();
    for (int index = 0; index < dir.getNameCount(); index++) {
      cursor = cursor == null ? dir.getName(index) : cursor.resolve(dir.getName(index));
      final Path segmentPath = cursor;
      JButton segBtn = new JButton(dir.getName(index).toString());
      segBtn.addActionListener(e -> navigateTo(segmentPath, true));
      breadcrumbPanel.add(segBtn);
    }
    breadcrumbPanel.revalidate();
    breadcrumbPanel.repaint();
  }

  private void refreshAll() {
    refreshDirectory();
    if (treeModel.getRoot() instanceof DefaultMutableTreeNode rootNode) {
      FolderTreeModel.loadChildren(rootNode, hiddenCheck.isSelected());
      treeModel.nodeStructureChanged(rootNode);
    }
  }

  private void refreshDirectory() {
    navigateTo(history.current(), false);
  }

  private void createNewFolder() {
    String name = JOptionPane.showInputDialog(this, "Folder name:", "New Folder",
        JOptionPane.PLAIN_MESSAGE);
    if (name == null) {
      return;
    }
    try {
      FileOps.createDirectory(history.current(), name);
      refreshAll();
    } catch (ExplorerException ex) {
      JOptionPane.showMessageDialog(this, ex.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
    }
  }

  private void createNewFile() {
    String name =
        JOptionPane.showInputDialog(this, "File name:", "New File", JOptionPane.PLAIN_MESSAGE);
    if (name == null) {
      return;
    }
    try {
      FileOps.createFile(history.current(), name);
      refreshDirectory();
    } catch (ExplorerException ex) {
      JOptionPane.showMessageDialog(this, ex.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
    }
  }

  private void renameSelected() {
    FileOps.FileEntry entry = selectedEntry();
    if (entry == null) {
      return;
    }
    String next =
        (String)
            JOptionPane.showInputDialog(
                this, "New name:", "Rename", JOptionPane.PLAIN_MESSAGE, null, null, entry.name());
    if (next == null) {
      return;
    }
    try {
      FileOps.rename(entry.path(), next);
      refreshAll();
    } catch (ExplorerException ex) {
      JOptionPane.showMessageDialog(this, ex.getMessage(), "Rename Error",
          JOptionPane.ERROR_MESSAGE);
    }
  }

  private void deleteSelected() {
    FileOps.FileEntry entry = selectedEntry();
    if (entry == null) {
      return;
    }
    int confirm =
        JOptionPane.showConfirmDialog(
            this,
            "Delete '" + entry.name() + "' permanently?",
            "Confirm Delete",
            JOptionPane.YES_NO_OPTION);
    if (confirm != JOptionPane.YES_OPTION) {
      return;
    }
    try {
      FileOps.deleteRecursive(entry.path());
      refreshAll();
    } catch (ExplorerException ex) {
      JOptionPane.showMessageDialog(this, ex.getMessage(), "Delete Error",
          JOptionPane.ERROR_MESSAGE);
    }
  }

  private void copyOrMoveSelected(boolean move) {
    FileOps.FileEntry entry = selectedEntry();
    if (entry == null) {
      return;
    }
    JFileChooser chooser = new JFileChooser(history.current().toFile());
    chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
    if (chooser.showDialog(this, move ? "Move Here" : "Copy Here") != JFileChooser.APPROVE_OPTION) {
      return;
    }
    final Path destDir = chooser.getSelectedFile().toPath();
    final AtomicBoolean cancelled = new AtomicBoolean(false);
    activeTransferCancel = cancelled;
    cancelTaskButton.setEnabled(true);
    progressBar.setIndeterminate(true);

    FileOps.CollisionResolver dialogResolver = (source, target) -> askCollisionOnEdt(target);
    SwingWorker<Void, String> worker =
        new SwingWorker<>() {
          @Override
          protected Void doInBackground() {
            if (move) {
              FileOps.moveInto(
                  entry.path(),
                  destDir,
                  dialogResolver,
                  cancelled,
                  prog -> publish(prog.currentItem()));
            } else {
              FileOps.copyInto(
                  entry.path(),
                  destDir,
                  dialogResolver,
                  cancelled,
                  prog -> publish(prog.currentItem()));
            }
            return null;
          }

          @Override
          protected void process(List<String> chunks) {
            if (!chunks.isEmpty()) {
              statusLabel.setText(
                  (move ? "Moving: " : "Copying: ") + chunks.get(chunks.size() - 1));
            }
          }

          @Override
          protected void done() {
            progressBar.setIndeterminate(false);
            cancelTaskButton.setEnabled(false);
            activeTransferCancel = null;
            try {
              get();
              refreshAll();
              statusLabel.setText(cancelled.get() ? "Operation cancelled." : "Transfer finished.");
            } catch (Exception ex) {
              Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
              JOptionPane.showMessageDialog(
                  ExplorerFrame.this,
                  cause.getMessage(),
                  "Transfer Error",
                  JOptionPane.ERROR_MESSAGE);
            }
          }
        };
    worker.execute();
  }

  private FileOps.CollisionAction askCollisionOnEdt(Path existingTarget) {
    final FileOps.CollisionAction[] choice = {FileOps.CollisionAction.SKIP};
    Runnable prompt =
        () -> {
          Object[] opts = {"Replace", "Keep Both", "Skip"};
          int picked =
              JOptionPane.showOptionDialog(
                  this,
                  "Target already exists:\n" + existingTarget.getFileName(),
                  "File Conflict",
                  JOptionPane.DEFAULT_OPTION,
                  JOptionPane.QUESTION_MESSAGE,
                  null,
                  opts,
                  opts[1]);
          choice[0] =
              switch (picked) {
                case 0 -> FileOps.CollisionAction.REPLACE;
                case 1 -> FileOps.CollisionAction.KEEP_BOTH;
                default -> FileOps.CollisionAction.SKIP;
              };
        };
    if (SwingUtilities.isEventDispatchThread()) {
      prompt.run();
    } else {
      try {
        SwingUtilities.invokeAndWait(prompt);
      } catch (Exception ex) {
        return FileOps.CollisionAction.SKIP;
      }
    }
    return choice[0];
  }

  private void showPropertiesSelected() {
    FileOps.FileEntry entry = selectedEntry();
    Path target = entry == null ? history.current() : entry.path();
    FileOps.PropertiesSummary summary = FileOps.computeProperties(target, new AtomicBoolean(false));
    String text =
        String.format(
            "Path: %s%nSize: %d bytes%nFiles: %d | Folders: %d%nPermissions: %s%nSkipped links: %d",
            summary.path(),
            summary.totalBytes(),
            summary.fileCount(),
            summary.directoryCount(),
            summary.permissionsText(),
            summary.skippedSymlinksOrCycles());
    JOptionPane.showMessageDialog(this, text, "Properties", JOptionPane.INFORMATION_MESSAGE);
  }

  private void startSearch() {
    String query = searchField.getText().trim();
    if (query.isEmpty()) {
      refreshDirectory();
      return;
    }
    if (activeSearch != null) {
      activeSearch.requestStop();
    }
    progressBar.setIndeterminate(true);
    cancelTaskButton.setEnabled(true);
    statusLabel.setText("Searching '" + query + "'...");
    activeSearch =
        new SearchTask(
            history.current(),
            query,
            hiddenCheck.isSelected(),
            results -> {
              progressBar.setIndeterminate(false);
              cancelTaskButton.setEnabled(false);
              tableModel.setEntries(results);
              statusLabel.setText("Found " + results.size() + " match(es) for '" + query + "'");
            },
            err -> {
              progressBar.setIndeterminate(false);
              cancelTaskButton.setEnabled(false);
              statusLabel.setText("Search error: " + err);
            });
    activeSearch.execute();
  }

  private void cancelRunningTask() {
    if (activeSearch != null) {
      activeSearch.requestStop();
      activeSearch = null;
    }
    if (activeTransferCancel != null) {
      activeTransferCancel.set(true);
    }
    progressBar.setIndeterminate(false);
    cancelTaskButton.setEnabled(false);
    statusLabel.setText("Cancellation requested.");
  }

  private FileOps.FileEntry selectedEntry() {
    int viewRow = fileTable.getSelectedRow();
    if (viewRow < 0) {
      return null;
    }
    return tableModel.entryAt(fileTable.convertRowIndexToModel(viewRow));
  }

  int visibleRowCount() {
    return tableModel.getRowCount();
  }
}
