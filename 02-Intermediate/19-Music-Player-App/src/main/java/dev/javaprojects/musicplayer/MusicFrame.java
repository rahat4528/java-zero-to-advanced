package dev.javaprojects.musicplayer;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.datatransfer.Transferable;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.io.Serial;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.DropMode;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSlider;
import javax.swing.JTable;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.TransferHandler;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.AbstractTableModel;

/**
 * Thin Swing UI presenting the drag-reorderable playlist table, transport buttons, seek & volume
 * sliders, shuffle/repeat toggles, and Space/Left/Right keyboard shortcuts cleanly.
 */
public final class MusicFrame extends JFrame {
  @Serial private static final long serialVersionUID = 1L;

  private final transient PlayerController controller;
  private final PlaylistTableModel tableModel = new PlaylistTableModel();
  private final JTable playlistTable = new JTable(tableModel);

  private final JLabel nowPlayingLabel = new JLabel("Stopped — Open files or folder to begin");
  private final JLabel timeLabel = new JLabel("0:00 / 0:00");
  private final JLabel statusLabel = new JLabel("Ready (Space: play/pause, Left/Right: +-5s)");
  private final JSlider seekSlider = new JSlider(0, 1000, 0);
  private final JSlider volumeSlider = new JSlider(0, 100, 80);
  private final JCheckBox muteCheck = new JCheckBox("Mute");
  private final JButton playPauseButton = new JButton("Play");
  private final JButton shuffleButton = new JButton("Shuffle: OFF");
  private final JButton repeatButton = new JButton("Repeat: OFF");

  private boolean refreshingUi;

  /** Constructs the desktop music player window wired to {@code controller}. */
  public MusicFrame(PlayerController controller) {
    super("Music Player App");
    this.controller = Objects.requireNonNull(controller, "controller");

    setDefaultCloseOperation(DISPOSE_ON_CLOSE);
    setPreferredSize(new Dimension(920, 580));

    final JPanel root = new JPanel(new BorderLayout(10, 10));
    root.setBorder(BorderFactory.createEmptyBorder(12, 14, 12, 14));
    root.add(buildTopToolbar(), BorderLayout.NORTH);
    root.add(buildTablePane(), BorderLayout.CENTER);
    root.add(buildControlsPanel(), BorderLayout.SOUTH);
    setContentPane(root);

    bindKeyboardShortcuts(root);
    controller.setListeners(
        () -> runOnEdt(this::refreshUi),
        msg -> runOnEdt(() -> statusLabel.setText(msg)));

    addWindowListener(
        new WindowAdapter() {
          @Override
          public void windowClosed(WindowEvent event) {
            controller.close();
          }
        });

    refreshUi();
    pack();
    setLocationRelativeTo(null);
  }

  private JPanel buildTopToolbar() {
    final JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
    final JButton openFilesBtn = new JButton("Open Files");
    openFilesBtn.addActionListener(event -> chooseFiles());
    final JButton openFolderBtn = new JButton("Open Folder");
    openFolderBtn.addActionListener(event -> chooseFolder());
    final JButton removeBtn = new JButton("Remove Selected");
    removeBtn.addActionListener(event -> removeSelected());
    final JButton saveM3uBtn = new JButton("Save .m3u8");
    saveM3uBtn.addActionListener(event -> savePlaylistDialog());
    final JButton loadM3uBtn = new JButton("Load .m3u8");
    loadM3uBtn.addActionListener(event -> loadPlaylistDialog());

    bar.add(openFilesBtn);
    bar.add(openFolderBtn);
    bar.add(removeBtn);
    bar.add(saveM3uBtn);
    bar.add(loadM3uBtn);
    return bar;
  }

  private JScrollPane buildTablePane() {
    playlistTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
    playlistTable.setDragEnabled(true);
    playlistTable.setDropMode(DropMode.INSERT_ROWS);
    playlistTable.setTransferHandler(new RowReorderHandler());
    playlistTable.addMouseListener(
        new java.awt.event.MouseAdapter() {
          @Override
          public void mouseClicked(java.awt.event.MouseEvent event) {
            if (event.getClickCount() == 2) {
              int row = playlistTable.getSelectedRow();
              if (row >= 0) {
                controller.playTrack(row);
              }
            }
          }
        });
    return new JScrollPane(playlistTable);
  }

  private JPanel buildControlsPanel() {
    final JPanel south = new JPanel(new BorderLayout(8, 8));

    final JPanel trackRow = new JPanel(new BorderLayout(8, 4));
    nowPlayingLabel.setFont(nowPlayingLabel.getFont().deriveFont(Font.BOLD, 14f));
    trackRow.add(nowPlayingLabel, BorderLayout.WEST);
    trackRow.add(timeLabel, BorderLayout.EAST);
    south.add(trackRow, BorderLayout.NORTH);

    seekSlider.addChangeListener(
        event -> {
          if (!refreshingUi && !seekSlider.getValueIsAdjusting()) {
            Track active = controller.currentTrack();
            if (active != null && active.durationMs() > 0) {
              long targetMs =
                  Math.round((seekSlider.getValue() / 1000.0) * active.durationMs());
              controller.seekMs(targetMs);
            }
          }
        });
    south.add(seekSlider, BorderLayout.CENTER);

    final JPanel transportRow = new JPanel(new BorderLayout(10, 4));
    final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
    final JButton prevBtn = new JButton("Prev");
    prevBtn.addActionListener(event -> controller.previous());
    playPauseButton.addActionListener(event -> controller.togglePlayPause());
    final JButton stopBtn = new JButton("Stop");
    stopBtn.addActionListener(event -> controller.stop());
    final JButton nextBtn = new JButton("Next");
    nextBtn.addActionListener(event -> controller.next());
    shuffleButton.addActionListener(
        event -> controller.setShuffle(!controller.isShuffle()));
    repeatButton.addActionListener(event -> controller.cycleRepeatMode());

    buttons.add(prevBtn);
    buttons.add(playPauseButton);
    buttons.add(stopBtn);
    buttons.add(nextBtn);
    buttons.add(shuffleButton);
    buttons.add(repeatButton);
    transportRow.add(buttons, BorderLayout.WEST);

    final JPanel volumeBox = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 2));
    volumeSlider.setPreferredSize(new Dimension(120, 24));
    volumeSlider.addChangeListener(
        event -> {
          if (!refreshingUi) {
            controller.setVolume(volumeSlider.getValue() / 100.0);
          }
        });
    muteCheck.addActionListener(
        event -> {
          if (!refreshingUi) {
            controller.toggleMute();
          }
        });
    volumeBox.add(new JLabel("Vol:"));
    volumeBox.add(volumeSlider);
    volumeBox.add(muteCheck);
    transportRow.add(volumeBox, BorderLayout.EAST);
    transportRow.add(statusLabel, BorderLayout.SOUTH);

    south.add(transportRow, BorderLayout.SOUTH);
    return south;
  }

  private void bindKeyboardShortcuts(JComponent root) {
    final var inputMap = root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);
    final var actionMap = root.getActionMap();
    inputMap.put(KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, 0), "togglePlayPause");
    actionMap.put(
        "togglePlayPause",
        new AbstractAction() {
          @Serial private static final long serialVersionUID = 1L;

          @Override
          public void actionPerformed(ActionEvent event) {
            controller.togglePlayPause();
          }
        });
    inputMap.put(KeyStroke.getKeyStroke(KeyEvent.VK_LEFT, 0), "seekBack");
    actionMap.put(
        "seekBack",
        new AbstractAction() {
          @Serial private static final long serialVersionUID = 1L;

          @Override
          public void actionPerformed(ActionEvent event) {
            controller.seekRelativeSeconds(-5);
          }
        });
    inputMap.put(KeyStroke.getKeyStroke(KeyEvent.VK_RIGHT, 0), "seekForward");
    actionMap.put(
        "seekForward",
        new AbstractAction() {
          @Serial private static final long serialVersionUID = 1L;

          @Override
          public void actionPerformed(ActionEvent event) {
            controller.seekRelativeSeconds(5);
          }
        });
  }

  private void chooseFiles() {
    JFileChooser chooser = new JFileChooser();
    chooser.setMultiSelectionEnabled(true);
    chooser.setFileFilter(
        new FileNameExtensionFilter("Audio files (wav, mp3, aiff, au)", "wav", "mp3", "aiff", "au"));
    if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
      List<Path> paths = Arrays.stream(chooser.getSelectedFiles()).map(File::toPath).toList();
      controller.addFiles(paths);
    }
  }

  private void chooseFolder() {
    JFileChooser chooser = new JFileChooser();
    chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
    if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
      controller.addFolder(chooser.getSelectedFile().toPath());
    }
  }

  private void removeSelected() {
    int row = playlistTable.getSelectedRow();
    if (row >= 0) {
      controller.removeTrack(row);
    }
  }

  private void savePlaylistDialog() {
    JFileChooser chooser = new JFileChooser();
    chooser.setFileFilter(new FileNameExtensionFilter("UTF-8 M3U8 Playlist", "m3u8"));
    if (chooser.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
      Path target = chooser.getSelectedFile().toPath();
      if (!target.toString().toLowerCase().endsWith(".m3u8")) {
        target = Path.of(target + ".m3u8");
      }
      controller.savePlaylist(target);
    }
  }

  private void loadPlaylistDialog() {
    JFileChooser chooser = new JFileChooser();
    chooser.setFileFilter(new FileNameExtensionFilter("M3U8 / M3U Playlist", "m3u8", "m3u"));
    if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
      controller.loadPlaylist(chooser.getSelectedFile().toPath());
    }
  }

  void refreshUi() {
    refreshingUi = true;
    try {
      List<Track> snapshot = controller.tracks();
      tableModel.update(snapshot, controller.currentIndex());
      Track active = controller.currentTrack();
      if (active == null) {
        nowPlayingLabel.setText("Stopped — Open files or folder");
        timeLabel.setText("0:00 / 0:00");
        seekSlider.setValue(0);
      } else {
        nowPlayingLabel.setText(active.title() + " [" + controller.state() + "]");
        long pos = controller.currentPositionMs();
        long dur = active.durationMs();
        timeLabel.setText(formatMs(pos) + " / " + formatMs(dur));
        int sliderVal = dur > 0 ? (int) Math.min(1000L, Math.round((pos * 1000.0) / dur)) : 0;
        seekSlider.setValue(sliderVal);
      }
      playPauseButton.setText(controller.state() == PlayerController.State.PLAYING ? "Pause" : "Play");
      shuffleButton.setText("Shuffle: " + (controller.isShuffle() ? "ON" : "OFF"));
      repeatButton.setText("Repeat: " + controller.repeatMode());
      volumeSlider.setValue((int) Math.round(controller.volume() * 100.0));
      muteCheck.setSelected(controller.isMuted());
    } finally {
      refreshingUi = false;
    }
  }

  private static String formatMs(long ms) {
    long totalSeconds = Math.max(0L, ms / 1000L);
    return String.format("%d:%02d", totalSeconds / 60L, totalSeconds % 60L);
  }

  private static void runOnEdt(Runnable task) {
    if (SwingUtilities.isEventDispatchThread()) {
      task.run();
    } else {
      SwingUtilities.invokeLater(task);
    }
  }

  int trackRowCount() {
    return tableModel.getRowCount();
  }

  private final class PlaylistTableModel extends AbstractTableModel {
    @Serial private static final long serialVersionUID = 1L;
    private static final String[] COLS = {"Playing", "Title", "Duration", "Status", "Path"};

    private transient List<Track> rows = List.of();
    private int activeIndex = -1;

    void update(List<Track> nextRows, int nextActive) {
      this.rows = nextRows;
      this.activeIndex = nextActive;
      fireTableDataChanged();
    }

    @Override
    public int getRowCount() {
      return rows.size();
    }

    @Override
    public int getColumnCount() {
      return COLS.length;
    }

    @Override
    public String getColumnName(int column) {
      return COLS[column];
    }

    @Override
    public Object getValueAt(int rowIndex, int columnIndex) {
      Track track = rows.get(rowIndex);
      return switch (columnIndex) {
        case 0 -> rowIndex == activeIndex ? ">" : "";
        case 1 -> track.title();
        case 2 -> track.formattedDuration();
        case 3 -> track.status() == Track.Status.READY ? "READY" : "ERROR: " + track.statusNote();
        case 4 -> track.path().getFileName() == null ? "" : track.path().getFileName().toString();
        default -> "";
      };
    }
  }

  private final class RowReorderHandler extends TransferHandler {
    @Serial private static final long serialVersionUID = 1L;

    @Override
    public int getSourceActions(JComponent component) {
      return MOVE;
    }

    @Override
    protected Transferable createTransferable(JComponent component) {
      return new StringSelection(Integer.toString(playlistTable.getSelectedRow()));
    }

    @Override
    public boolean canImport(TransferSupport support) {
      return support.isDrop() && support.isDataFlavorSupported(DataFlavor.stringFlavor);
    }

    @Override
    public boolean importData(TransferSupport support) {
      if (!canImport(support)) {
        return false;
      }
      try {
        JTable.DropLocation dl = (JTable.DropLocation) support.getDropLocation();
        int from = Integer.parseInt((String) support.getTransferable()
            .getTransferData(DataFlavor.stringFlavor));
        int to = dl.getRow();
        if (to > from) {
          to--;
        }
        if (from >= 0
            && to >= 0
            && from < tableModel.getRowCount()
            && to < tableModel.getRowCount()) {
          controller.moveTrack(from, to);
          return true;
        }
      } catch (Exception ex) {
        statusLabel.setText("Reorder failed: " + ex.getMessage());
      }
      return false;
    }
  }
}
