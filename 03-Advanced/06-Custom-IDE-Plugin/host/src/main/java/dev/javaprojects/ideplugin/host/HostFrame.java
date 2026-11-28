package dev.javaprojects.ideplugin.host;

import dev.javaprojects.ideplugin.api.EditorEvent;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.Serial;
import java.nio.file.Path;
import java.util.Objects;
import javax.swing.JFrame;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.Element;

/** Minimal Swing editor host exposing registered plugin commands and plugin log output cleanly. */
public final class HostFrame extends JFrame {
  @Serial private static final long serialVersionUID = 1L;

  private final JTextArea editorArea = new JTextArea();
  private final JTextArea consoleArea = new JTextArea(6, 60);
  private final JMenu pluginsMenu = new JMenu("Plugins");
  private final transient CommandRegistry registry = new CommandRegistry();
  private final transient PluginManager pluginManager;
  private final transient Path pluginsDir;

  /** Constructs the host editor window scanning {@code pluginsDir} for JAR plugins. */
  public HostFrame(Path pluginsDir) {
    super("Custom IDE Plugin Host");
    this.pluginsDir = Objects.requireNonNull(pluginsDir, "pluginsDir");

    setDefaultCloseOperation(DISPOSE_ON_CLOSE);
    setPreferredSize(new Dimension(920, 620));

    editorArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 14));
    consoleArea.setEditable(false);
    consoleArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));

    HostApiImpl.EditorBuffer buffer =
        new HostApiImpl.EditorBuffer() {
          @Override
          public String getText() {
            return editorArea.getText();
          }

          @Override
          public void replaceRange(int start, int end, String replacement) {
            editorArea.replaceRange(replacement, start, end);
          }

          @Override
          public void jumpToLine(int oneBasedLine) {
            Element root = editorArea.getDocument().getDefaultRootElement();
            int idx = Math.max(0, Math.min(oneBasedLine - 1, root.getElementCount() - 1));
            editorArea.setCaretPosition(root.getElement(idx).getStartOffset());
            editorArea.requestFocusInWindow();
          }
        };

    this.pluginManager =
        new PluginManager(
            buffer,
            registry,
            this::appendLog,
            (title, body) ->
                runOnEdt(
                    () ->
                        JOptionPane.showMessageDialog(
                            HostFrame.this, body, title, JOptionPane.INFORMATION_MESSAGE)),
            null);

    editorArea
        .getDocument()
        .addDocumentListener(
            new DocumentListener() {
              @Override
              public void insertUpdate(DocumentEvent e) {
                registry.publishEvent(
                    new EditorEvent(EditorEvent.Type.TEXT_CHANGED, 0, "insert"),
                    HostFrame.this::appendLog);
              }

              @Override
              public void removeUpdate(DocumentEvent e) {
                registry.publishEvent(
                    new EditorEvent(EditorEvent.Type.TEXT_CHANGED, 0, "remove"),
                    HostFrame.this::appendLog);
              }

              @Override
              public void changedUpdate(DocumentEvent e) {}
            });

    final JMenuBar menuBar = new JMenuBar();
    menuBar.add(pluginsMenu);
    setJMenuBar(menuBar);

    final JSplitPane split =
        new JSplitPane(
            JSplitPane.VERTICAL_SPLIT,
            new JScrollPane(editorArea),
            new JScrollPane(consoleArea));
    split.setResizeWeight(0.75);
    setContentPane(split);

    addWindowListener(
        new WindowAdapter() {
          @Override
          public void windowClosed(WindowEvent event) {
            pluginManager.unloadAll();
          }
        });

    reloadPlugins();
    pack();
    setLocationRelativeTo(null);
  }

  /** Reloads plugins from disk and rebuilds dynamic plugin menu actions cleanly. */
  public void reloadPlugins() {
    pluginManager.reloadAll(pluginsDir);
    rebuildPluginsMenu();
  }

  private void rebuildPluginsMenu() {
    pluginsMenu.removeAll();
    final JMenuItem reloadItem = new JMenuItem("Reload All Plugins");
    reloadItem.addActionListener(e -> reloadPlugins());
    pluginsMenu.add(reloadItem);
    pluginsMenu.addSeparator();

    for (CommandRegistry.RegisteredCommand cmd : registry.listCommands()) {
      JMenuItem item = new JMenuItem(cmd.label() + " [" + cmd.pluginId() + "]");
      item.addActionListener(e -> registry.executeSafely(cmd.id(), this::appendLog));
      pluginsMenu.add(item);
    }
    pluginsMenu.addSeparator();
    for (PluginManifest manifest : pluginManager.activeManifests()) {
      JMenuItem unloadItem = new JMenuItem("Unload " + manifest.id());
      unloadItem.addActionListener(
          e -> {
            pluginManager.unload(manifest.id());
            rebuildPluginsMenu();
          });
      pluginsMenu.add(unloadItem);
    }
  }

  private void appendLog(String line) {
    runOnEdt(() -> consoleArea.append(line + "\n"));
  }

  private static void runOnEdt(Runnable task) {
    if (SwingUtilities.isEventDispatchThread()) {
      task.run();
    } else {
      SwingUtilities.invokeLater(task);
    }
  }

  int loadedPluginCount() {
    return pluginManager.activeManifests().size();
  }
}
