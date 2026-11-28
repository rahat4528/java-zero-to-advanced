package dev.javaprojects.downloader;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.net.URI;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.table.DefaultTableModel;

/** Swing UI for managing authorized HTTP/HTTPS resumable & segmented file downloads. */
public final class DownloaderFrame extends JFrame {
  private static final long serialVersionUID = 1L;

  private final transient DownloadEngine engine;
  private final transient DownloadQueueStore queueStore;
  private final transient AtomicBoolean activeCancel = new AtomicBoolean(false);

  private final JTextField urlField = new JTextField(28);
  private final JTextField outDirField = new JTextField("downloads", 14);
  private final JSpinner segmentsSpinner = new JSpinner(new SpinnerNumberModel(4, 1, 8, 1));
  private final JTextField shaField = new JTextField(16);
  private final DefaultTableModel tableModel =
      new DefaultTableModel(new Object[] {"ID", "Status", "File", "Progress", "Message"}, 0) {
        private static final long serialVersionUID = 1L;

        @Override
        public boolean isCellEditable(int row, int col) {
          return false;
        }
      };
  private final JTable queueTable = new JTable(tableModel);

  /** Builds Swing download manager backed by existing engine and queue persistence store. */
  public DownloaderFrame(DownloadEngine engine, DownloadQueueStore queueStore) {
    super("12-YouTube-Video-Downloader (General HTTP/HTTPS Resumable Downloader)");
    this.engine = engine;
    this.queueStore = queueStore;
    setDefaultCloseOperation(DISPOSE_ON_CLOSE);
    setSize(960, 620);
    setLocationRelativeTo(null);

    JLabel notice =
        new JLabel(
            " AUTHORIZED DIRECT HTTP(S) URLs ONLY — NO DRM CIRCUMVENTION OR PLATFORM SCRAPING ");
    notice.setOpaque(true);
    notice.setBackground(new Color(255, 240, 195));
    notice.setBorder(BorderFactory.createEmptyBorder(6, 10, 6, 10));

    JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
    JButton addBtn = new JButton("Queue & Download");
    JButton pauseBtn = new JButton("Pause Active");
    JButton refreshBtn = new JButton("Reload Queue");

    addBtn.addActionListener(e -> queueAndStart());
    pauseBtn.addActionListener(e -> activeCancel.set(true));
    refreshBtn.addActionListener(e -> refreshTable());

    controls.add(new JLabel("URL:"));
    controls.add(urlField);
    controls.add(new JLabel("Dir:"));
    controls.add(outDirField);
    controls.add(new JLabel("Segments:"));
    controls.add(segmentsSpinner);
    controls.add(new JLabel("SHA-256:"));
    controls.add(shaField);
    controls.add(addBtn);
    controls.add(pauseBtn);
    controls.add(refreshBtn);

    JPanel north = new JPanel(new BorderLayout());
    north.add(notice, BorderLayout.NORTH);
    north.add(controls, BorderLayout.SOUTH);

    setLayout(new BorderLayout(6, 6));
    add(north, BorderLayout.NORTH);
    add(new JScrollPane(queueTable), BorderLayout.CENTER);
    refreshTable();
  }

  private void queueAndStart() {
    String rawUrl = urlField.getText().trim();
    if (rawUrl.isEmpty()) {
      return;
    }
    URI uri;
    try {
      uri = URI.create(rawUrl);
    } catch (IllegalArgumentException ex) {
      JOptionPane.showMessageDialog(this, ex.getMessage(), "Invalid URL", JOptionPane.ERROR_MESSAGE);
      return;
    }

    String id = UUID.randomUUID().toString().substring(0, 8);
    Path outDir = Path.of(outDirField.getText().trim());
    int segs = ((Number) segmentsSpinner.getValue()).intValue();
    String sha = shaField.getText().trim();
    DownloadQueueStore.QueueItem queued =
        new DownloadQueueStore.QueueItem(
            id,
            rawUrl,
            outDir.toString(),
            SafeFilename.sanitize(rawUrl),
            segs,
            sha,
            DownloadQueueStore.QueueStatus.RUNNING,
            0L,
            0L,
            "Starting...");
    queueStore.upsert(queued);
    refreshTable();

    activeCancel.set(false);
    new SwingWorker<DownloadEngine.DownloadOutcome, Void>() {
      @Override
      protected DownloadEngine.DownloadOutcome doInBackground() {
        return engine.download(
            new DownloadEngine.DownloadRequest(uri, outDir, null, segs, sha),
            activeCancel,
            (done, total) ->
                SwingUtilities.invokeLater(
                    () -> {
                      queueStore.upsert(
                          new DownloadQueueStore.QueueItem(
                              id,
                              rawUrl,
                              outDir.toString(),
                              queued.filename(),
                              segs,
                              sha,
                              DownloadQueueStore.QueueStatus.RUNNING,
                              done,
                              total,
                              "Downloading..."));
                      refreshTable();
                    }));
      }

      @Override
      protected void done() {
        try {
          DownloadEngine.DownloadOutcome outcome = get();
          queueStore.upsert(
              new DownloadQueueStore.QueueItem(
                  id,
                  rawUrl,
                  outDir.toString(),
                  outcome.targetFile().getFileName().toString(),
                  segs,
                  sha,
                  DownloadQueueStore.QueueStatus.COMPLETED,
                  outcome.bytesDownloaded(),
                  outcome.bytesDownloaded(),
                  "SHA-256=" + outcome.sha256Hex().substring(0, 12)));
        } catch (Exception ex) {
          queueStore.upsert(
              new DownloadQueueStore.QueueItem(
                  id,
                  rawUrl,
                  outDir.toString(),
                  queued.filename(),
                  segs,
                  sha,
                  activeCancel.get()
                      ? DownloadQueueStore.QueueStatus.PAUSED
                      : DownloadQueueStore.QueueStatus.FAILED,
                  0L,
                  0L,
                  ex.getMessage()));
        }
        refreshTable();
      }
    }.execute();
  }

  private void refreshTable() {
    List<DownloadQueueStore.QueueItem> items = queueStore.loadAll();
    tableModel.setRowCount(0);
    for (DownloadQueueStore.QueueItem item : items) {
      String prog =
          item.totalBytes() > 0
              ? (item.bytesDownloaded() * 100 / item.totalBytes()) + "% (" + item.bytesDownloaded() + " B)"
              : item.bytesDownloaded() + " B";
      tableModel.addRow(
          new Object[] {item.id(), item.status(), item.filename(), prog, item.message()});
    }
  }
}
