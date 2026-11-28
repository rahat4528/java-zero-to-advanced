package dev.javaprojects.compilerui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JTextPane;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.DefaultTableModel;
import javax.swing.text.BadLocationException;
import javax.swing.text.Element;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;

/** Swing UI integrating Java editor, gutter diagnostics, compiler presets, runner, and lexer. */
public final class CompilerFrame extends JFrame {
  private static final long serialVersionUID = 1L;

  private final transient CompilerService compilerService = new CompilerService();
  private final transient ProcessRunner processRunner = new ProcessRunner();
  private final transient ExecutorService executor =
      Executors.newSingleThreadExecutor(
          runnable -> {
            Thread t = new Thread(runnable, "compilerui-worker");
            t.setDaemon(true);
            return t;
          });

  private final JTextArea editorArea = new JTextArea();
  private final LineMarkerGutter gutter = new LineMarkerGutter(editorArea);
  private final JComboBox<String> releaseBox = new JComboBox<>(new String[] {"21", "17"});
  private final JCheckBox lintCheck = new JCheckBox("-Xlint:all", true);
  private final JCheckBox debugCheck = new JCheckBox("-g", true);
  private final JCheckBox previewCheck = new JCheckBox("--enable-preview", false);
  private final JComboBox<String> mainClassBox = new JComboBox<>();
  private final JTextPane consolePane = new JTextPane();
  private final JTextField stdinField = new JTextField();
  private final DefaultTableModel diagModel =
      new DefaultTableModel(new Object[] {"Severity", "File", "Line", "Col", "Message"}, 0) {
        private static final long serialVersionUID = 1L;

        @Override
        public boolean isCellEditable(int row, int col) {
          return false;
        }
      };
  private final JTable diagTable = new JTable(diagModel);
  private final DefaultTableModel tokenModel =
      new DefaultTableModel(new Object[] {"#", "Type", "Line:Col", "Lexeme"}, 0) {
        private static final long serialVersionUID = 1L;

        @Override
        public boolean isCellEditable(int row, int col) {
          return false;
        }
      };
  private final JTable tokenTable = new JTable(tokenModel);
  private final JLabel statusLabel = new JLabel("Ready");

  private transient Path currentFile;
  private transient Path workspaceDir;
  private transient Path outputDir;

  /** Initializes compiler workspace, sample program, menus, diagnostics table, and runner UI. */
  public CompilerFrame(Path initialFile) {
    super("07-Java-Compiler-UI");
    setDefaultCloseOperation(DISPOSE_ON_CLOSE);
    setSize(1080, 720);
    setLocationRelativeTo(null);

    try {
      this.workspaceDir = Files.createTempDirectory("java-compiler-ui-ws-");
      this.outputDir = workspaceDir.resolve("out");
      this.currentFile =
          initialFile != null ? initialFile : workspaceDir.resolve("src").resolve("SampleApp.java");
      Files.createDirectories(currentFile.getParent());
    } catch (IOException ex) {
      throw new CompilerException("Failed initializing workspace directory", ex);
    }

    initLayout();
    loadInitialContent(initialFile);

    addWindowListener(
        new WindowAdapter() {
          @Override
          public void windowClosed(WindowEvent e) {
            processRunner.stopRunningProcess();
            executor.shutdownNow();
          }
        });
  }

  private void initLayout() {
    JPanel toolbar = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
    JButton openBtn = new JButton("Open");
    JButton saveBtn = new JButton("Save");
    JButton compileBtn = new JButton("Compile");
    JButton runBtn = new JButton("Run");
    JButton stopBtn = new JButton("Stop");
    JButton lexBtn = new JButton("Refresh Lexer");

    openBtn.addActionListener(e -> openFileDialog());
    saveBtn.addActionListener(e -> saveActiveBuffer());
    compileBtn.addActionListener(e -> triggerCompile(false));
    runBtn.addActionListener(e -> triggerCompile(true));
    stopBtn.addActionListener(e -> {
      processRunner.stopRunningProcess();
      appendConsole(Color.ORANGE.darker(), "\n[Stopped active process]\n");
    });
    lexBtn.addActionListener(e -> refreshLexerTable());

    toolbar.add(openBtn);
    toolbar.add(saveBtn);
    toolbar.add(new JLabel("Release:"));
    toolbar.add(releaseBox);
    toolbar.add(lintCheck);
    toolbar.add(debugCheck);
    toolbar.add(previewCheck);
    toolbar.add(new JLabel("Main:"));
    mainClassBox.setPreferredSize(new Dimension(190, 26));
    toolbar.add(mainClassBox);
    toolbar.add(compileBtn);
    toolbar.add(runBtn);
    toolbar.add(stopBtn);
    toolbar.add(lexBtn);

    editorArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 14));
    editorArea.setTabSize(2);
    editorArea
        .getDocument()
        .addDocumentListener(
            new DocumentListener() {
              @Override
              public void insertUpdate(DocumentEvent e) {
                gutter.repaint();
              }

              @Override
              public void removeUpdate(DocumentEvent e) {
                gutter.repaint();
              }

              @Override
              public void changedUpdate(DocumentEvent e) {
                gutter.repaint();
              }
            });

    JScrollPane editorScroll = new JScrollPane(editorArea);
    editorScroll.setRowHeaderView(gutter);

    consolePane.setEditable(false);
    consolePane.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));

    JPanel stdinBar = new JPanel(new BorderLayout(4, 4));
    JButton sendStdinBtn = new JButton("Send stdin");
    Runnable sendAction =
        () -> {
          String line = stdinField.getText();
          stdinField.setText("");
          appendConsole(Color.BLUE, "> " + line + "\n");
          processRunner.sendStdinLine(line);
        };
    sendStdinBtn.addActionListener(e -> sendAction.run());
    stdinField.addActionListener(e -> sendAction.run());
    stdinBar.add(new JLabel("stdin:"), BorderLayout.WEST);
    stdinBar.add(stdinField, BorderLayout.CENTER);
    stdinBar.add(sendStdinBtn, BorderLayout.EAST);

    JPanel consoleTab = new JPanel(new BorderLayout(4, 4));
    consoleTab.add(new JScrollPane(consolePane), BorderLayout.CENTER);
    consoleTab.add(stdinBar, BorderLayout.SOUTH);

    diagTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
    diagTable.addMouseListener(
        new MouseAdapter() {
          @Override
          public void mouseClicked(MouseEvent e) {
            if (e.getClickCount() == 2) {
              jumpToSelectedDiagnostic();
            }
          }
        });

    JTabbedPane bottomTabs = new JTabbedPane();
    bottomTabs.addTab("Console", consoleTab);
    bottomTabs.addTab("Diagnostics", new JScrollPane(diagTable));
    bottomTabs.addTab("Lexer Tokens", new JScrollPane(tokenTable));

    JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, editorScroll, bottomTabs);
    split.setResizeWeight(0.62);

    statusLabel.setBorder(BorderFactory.createEmptyBorder(3, 8, 3, 8));
    setLayout(new BorderLayout());
    add(toolbar, BorderLayout.NORTH);
    add(split, BorderLayout.CENTER);
    add(statusLabel, BorderLayout.SOUTH);
  }

  private void loadInitialContent(Path initialFile) {
    try {
      if (initialFile != null && Files.exists(initialFile)) {
        editorArea.setText(Files.readString(initialFile, StandardCharsets.UTF_8));
      } else {
        String sample =
            """
            public class SampleApp {
              public static void main(String[] args) {
                String block = \"\"\"
                    Hello from Java 21!
                    // not a comment inside text block
                    \"\"\";
                System.out.println(block.trim());
              }
            }
            """;
        editorArea.setText(sample);
        Files.writeString(currentFile, sample, StandardCharsets.UTF_8);
      }
      refreshMainCandidates();
      refreshLexerTable();
    } catch (IOException ex) {
      throw new CompilerException("Failed loading initial file", ex);
    }
  }

  private void openFileDialog() {
    JFileChooser chooser = new JFileChooser(currentFile.getParent().toFile());
    if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
      currentFile = chooser.getSelectedFile().toPath();
      try {
        editorArea.setText(Files.readString(currentFile, StandardCharsets.UTF_8));
        editorArea.setCaretPosition(0);
        refreshMainCandidates();
        refreshLexerTable();
        statusLabel.setText("Opened " + currentFile);
      } catch (IOException ex) {
        JOptionPane.showMessageDialog(
            this, ex.getMessage(), "Open Failed", JOptionPane.ERROR_MESSAGE);
      }
    }
  }

  private void saveActiveBuffer() {
    try {
      Files.createDirectories(currentFile.getParent());
      Files.writeString(currentFile, editorArea.getText(), StandardCharsets.UTF_8);
      statusLabel.setText("Saved " + currentFile.getFileName());
    } catch (IOException ex) {
      JOptionPane.showMessageDialog(this, ex.getMessage(), "Save Failed", JOptionPane.ERROR_MESSAGE);
    }
  }

  private CompileFlagPreset readPreset() {
    String rel = String.valueOf(releaseBox.getSelectedItem());
    return new CompileFlagPreset(
        rel, lintCheck.isSelected(), debugCheck.isSelected(), previewCheck.isSelected());
  }

  private void refreshMainCandidates() {
    mainClassBox.removeAllItems();
    try {
      List<MainClassFinder.MainEntry> entries =
          MainClassFinder.findMainClasses(List.of(currentFile));
      for (MainClassFinder.MainEntry entry : entries) {
        mainClassBox.addItem(entry.binaryClassName());
      }
    } catch (RuntimeException ex) {
      statusLabel.setText("Main scan note: " + ex.getMessage());
    }
  }

  private void refreshLexerTable() {
    tokenModel.setRowCount(0);
    List<JavaLexer.Token> tokens = JavaLexer.tokenize(editorArea.getText());
    int index = 1;
    for (JavaLexer.Token tok : tokens) {
      String shown = tok.lexeme().replace("\r", "").replace("\n", "\\n");
      tokenModel.addRow(
          new Object[] {index++, tok.type(), tok.line() + ":" + tok.column(), shown});
    }
  }

  private void triggerCompile(boolean runAfter) {
    saveActiveBuffer();
    refreshMainCandidates();
    refreshLexerTable();
    CompileFlagPreset preset = readPreset();
    consolePane.setText("");
    statusLabel.setText("Compiling...");

    executor.submit(
        () -> {
          try {
            CompilerService.CompileResult result =
                compilerService.compile(List.of(currentFile), preset, outputDir);
            SwingUtilities.invokeLater(() -> applyCompileResult(result));
            if (!result.success()) {
              return;
            }
            if (runAfter) {
              Object selected = mainClassBox.getSelectedItem();
              if (selected == null || selected.toString().isBlank()) {
                SwingUtilities.invokeLater(
                    () -> {
                      appendConsole(
                          Color.RED,
                          "Error: No main(String[] args) class found in "
                              + currentFile.getFileName()
                              + "\n");
                      statusLabel.setText("Missing main class");
                    });
                return;
              }
              ProcessRunner.RunResult runRes =
                  processRunner.run(
                      currentFile.getParent(),
                      outputDir,
                      selected.toString(),
                      preset,
                      Duration.ofSeconds(10),
                      null,
                      (kind, chunk) ->
                          SwingUtilities.invokeLater(
                              () ->
                                  appendConsole(
                                      kind == ProcessRunner.StreamKind.STDERR
                                          ? Color.RED
                                          : new Color(20, 120, 40),
                                      chunk)));
              SwingUtilities.invokeLater(
                  () -> {
                    String msg =
                        runRes.timedOut()
                            ? "\n[Process killed after 10s timeout]\n"
                            : "\n[Exited with code "
                                + runRes.exitCode()
                                + " in "
                                + runRes.durationMs()
                                + " ms]\n";
                    appendConsole(runRes.timedOut() ? Color.RED : Color.BLUE, msg);
                    statusLabel.setText(runRes.timedOut() ? "Timed out" : "Run finished");
                  });
            }
          } catch (RuntimeException ex) {
            SwingUtilities.invokeLater(
                () -> {
                  appendConsole(Color.RED, "Error: " + ex.getMessage() + "\n");
                  statusLabel.setText("Failed");
                });
          }
        });
  }

  private void applyCompileResult(CompilerService.CompileResult result) {
    diagModel.setRowCount(0);
    Map<Integer, DiagnosticItem.Severity> markers = new HashMap<>();
    for (DiagnosticItem item : result.diagnostics()) {
      String fileName = item.file() == null ? "" : String.valueOf(item.file().getFileName());
      diagModel.addRow(
          new Object[] {
            item.severity(), fileName, item.line(), item.column(), item.message()
          });
      if (item.line() > 0) {
        markers.merge(
            (int) item.line(),
            item.severity(),
            (a, b) -> a == DiagnosticItem.Severity.ERROR ? a : b);
      }
    }
    gutter.setMarkers(markers);
    if (result.success()) {
      appendConsole(Color.BLUE, "[Compilation succeeded]\n");
      statusLabel.setText("Compiled OK");
    } else {
      appendConsole(Color.RED, "[Compilation failed]\n" + result.rawOutput());
      statusLabel.setText("Compile failed (" + result.diagnostics().size() + " diagnostic(s))");
    }
  }

  private void jumpToSelectedDiagnostic() {
    int row = diagTable.getSelectedRow();
    if (row < 0) {
      return;
    }
    long line = ((Number) diagModel.getValueAt(row, 2)).longValue();
    long col = ((Number) diagModel.getValueAt(row, 3)).longValue();
    Element root = editorArea.getDocument().getDefaultRootElement();
    int zeroLine = Math.max(0, Math.min((int) line - 1, root.getElementCount() - 1));
    Element lineElem = root.getElement(zeroLine);
    int offset =
        Math.min(
            lineElem.getStartOffset() + Math.max(0, (int) col - 1),
            Math.max(lineElem.getStartOffset(), lineElem.getEndOffset() - 1));
    editorArea.requestFocusInWindow();
    editorArea.setCaretPosition(offset);
  }

  private void appendConsole(Color color, String text) {
    StyledDocument doc = consolePane.getStyledDocument();
    SimpleAttributeSet attrs = new SimpleAttributeSet();
    StyleConstants.setForeground(attrs, color);
    try {
      doc.insertString(doc.getLength(), text, attrs);
      consolePane.setCaretPosition(doc.getLength());
    } catch (BadLocationException ignored) {
      // Append offsets are always valid at doc.getLength().
    }
  }

  /** Line-number gutter painting colored error/warning markers beside editor lines. */
  private static final class LineMarkerGutter extends JPanel {
    private static final long serialVersionUID = 1L;
    private final JTextArea textArea;
    private transient Map<Integer, DiagnosticItem.Severity> markers = Map.of();

    LineMarkerGutter(JTextArea textArea) {
      this.textArea = textArea;
      setPreferredSize(new Dimension(48, 400));
      setBackground(new Color(242, 244, 248));
    }

    void setMarkers(Map<Integer, DiagnosticItem.Severity> markers) {
      this.markers = Map.copyOf(markers);
      repaint();
    }

    @Override
    protected void paintComponent(Graphics g) {
      super.paintComponent(g);
      Graphics2D g2 = (Graphics2D) g;
      g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      g2.setFont(textArea.getFont());
      FontMetrics fm = g2.getFontMetrics();
      int lineHeight = fm.getHeight();
      int lineCount = Math.max(1, textArea.getLineCount());
      for (int line = 1; line <= lineCount; line++) {
        int y = (line - 1) * lineHeight;
        DiagnosticItem.Severity sev = markers.get(line);
        if (sev != null) {
          g2.setColor(
              sev == DiagnosticItem.Severity.ERROR ? new Color(210, 40, 40) : new Color(210, 140, 0));
          g2.fillOval(4, y + 4, 8, 8);
        }
        g2.setColor(new Color(110, 120, 135));
        String num = String.valueOf(line);
        g2.drawString(num, getWidth() - fm.stringWidth(num) - 6, y + fm.getAscent());
      }
    }
  }
}
