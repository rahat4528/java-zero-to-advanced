package dev.javaprojects.codeeditor;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.io.Serial;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.swing.AbstractAction;
import javax.swing.JComponent;
import javax.swing.JScrollPane;
import javax.swing.JTextPane;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultHighlighter;
import javax.swing.text.Element;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;
import javax.swing.undo.UndoManager;

/**
 * Single open editor buffer encapsulating {@link JTextPane}, current-line painting, gutter, undo
 * manager, BOM/EOL metadata, and 1 MiB-capped incremental highlighting.
 */
public final class EditorTab {
  /** Maximum document size highlighted in real time ({@code 1 MiB}). */
  public static final int MAX_HIGHLIGHT_BYTES = 1_048_576;

  private final JTextPane textPane;
  private final JScrollPane scrollPane;
  private final LineNumberGutter gutter;
  private final UndoManager undoManager = new UndoManager();
  private final List<Tokenizer.LineResult> lexerCache = new ArrayList<>();

  private Path filePath;
  private LanguageDefinition language;
  private ThemePalette theme;
  private boolean hasUtf8Bom;
  private DocumentIO.EolStyle eolStyle = DocumentIO.EolStyle.LF;
  private boolean dirty;
  private boolean highlightingDisabledForSize;
  private boolean ignoreSaveModFlag;
  private Object bracketHighlightTagA;
  private Object bracketHighlightTagB;

  /** Creates a new empty or file-backed editor tab cleanly. */
  public EditorTab(
      Path filePath,
      String initialText,
      boolean hasUtf8Bom,
      DocumentIO.EolStyle eolStyle,
      LanguageDefinition language,
      ThemePalette theme,
      int fontSize,
      Runnable onStateChanged) {
    this.filePath = filePath;
    this.hasUtf8Bom = hasUtf8Bom;
    this.eolStyle = eolStyle;
    this.language = language;
    this.theme = theme;

    this.textPane =
        new JTextPane() {
          @Serial private static final long serialVersionUID = 1L;

          @Override
          protected void paintComponent(Graphics graphics) {
            paintCurrentLine(graphics);
            super.paintComponent(graphics);
          }
        };
    this.textPane.setOpaque(false);
    this.textPane.setFont(new Font(Font.MONOSPACED, Font.PLAIN, fontSize));
    this.textPane.setText(initialText == null ? "" : initialText);

    this.gutter = new LineNumberGutter(textPane, theme);
    this.scrollPane = new JScrollPane(textPane);
    this.scrollPane.setRowHeaderView(gutter);
    applyTheme(theme, fontSize);

    this.textPane.getDocument().addUndoableEditListener(e -> undoManager.addEdit(e.getEdit()));
    this.textPane
        .getDocument()
        .addDocumentListener(
            new DocumentListener() {
              @Override
              public void insertUpdate(DocumentEvent e) {
                onDocumentEdited(e.getOffset(), onStateChanged);
              }

              @Override
              public void removeUpdate(DocumentEvent e) {
                onDocumentEdited(e.getOffset(), onStateChanged);
              }

              @Override
              public void changedUpdate(DocumentEvent e) {}
            });
    this.textPane.addCaretListener(
        e -> {
          textPane.repaint();
          updateBracketHighlights();
          onStateChanged.run();
        });
    bindTabShortcuts();
    rehighlightFull();
    this.dirty = false;
  }

  private void bindTabShortcuts() {
    var im = textPane.getInputMap(JComponent.WHEN_FOCUSED);
    var am = textPane.getActionMap();
    im.put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "autoIndentNewline");
    am.put(
        "autoIndentNewline",
        new AbstractAction() {
          @Serial private static final long serialVersionUID = 1L;

          @Override
          public void actionPerformed(ActionEvent event) {
            try {
              int caret = textPane.getCaretPosition();
              String full = textPane.getDocument().getText(0, textPane.getDocument().getLength());
              String indent = EditorAlgorithms.computeAutoIndent(full, caret);
              textPane.getDocument().insertString(caret, "\n" + indent, null);
            } catch (BadLocationException ignored) {
              // Safe fallback.
            }
          }
        });
  }

  private void paintCurrentLine(Graphics graphics) {
    graphics.setColor(theme.background());
    graphics.fillRect(0, 0, textPane.getWidth(), textPane.getHeight());
    try {
      Rectangle caretRect = textPane.modelToView2D(textPane.getCaretPosition()).getBounds();
      graphics.setColor(theme.currentLine());
      graphics.fillRect(0, caretRect.y, textPane.getWidth(), caretRect.height);
    } catch (Exception ignored) {
      // Ignore transient view state during resize.
    }
  }

  private void onDocumentEdited(int offset, Runnable onStateChanged) {
    dirty = true;
    gutter.updatePreferredWidth();
    gutter.repaint();
    SwingUtilities.invokeLater(
        () -> {
          applyIncrementalHighlightAtOffset(offset);
          onStateChanged.run();
        });
  }

  /** Re-highlights from modified line forward until multiline lexer state converges cleanly. */
  public void applyIncrementalHighlightAtOffset(int offset) {
    String text = currentText();
    if (text.getBytes(StandardCharsets.UTF_8).length > MAX_HIGHLIGHT_BYTES) {
      highlightingDisabledForSize = true;
      clearSyntaxStyles();
      return;
    }
    highlightingDisabledForSize = false;
    List<String> lines = Arrays.asList(text.split("\n", -1));
    Element root = textPane.getDocument().getDefaultRootElement();
    int lineIdx = Math.max(0, root.getElementIndex(Math.min(offset, text.length())));
    int changedLines = Tokenizer.rehighlightFromLine(lines, lineIdx, lexerCache, language);
    int limit = Math.min(lines.size(), lineIdx + changedLines);
    applyLineStyles(lines, lineIdx, limit);
  }

  /** Re-tokenizes the entire buffer cleanly when switching language or theme. */
  public void rehighlightFull() {
    lexerCache.clear();
    String text = currentText();
    if (text.getBytes(StandardCharsets.UTF_8).length > MAX_HIGHLIGHT_BYTES) {
      highlightingDisabledForSize = true;
      clearSyntaxStyles();
      return;
    }
    highlightingDisabledForSize = false;
    List<String> lines = Arrays.asList(text.split("\n", -1));
    lexerCache.addAll(Tokenizer.tokenizeAll(text, language));
    applyLineStyles(lines, 0, lines.size());
  }

  private void applyLineStyles(List<String> lines, int startLine, int endLineExclusive) {
    StyledDocument doc = textPane.getStyledDocument();
    SimpleAttributeSet baseAttr = new SimpleAttributeSet();
    StyleConstants.setForeground(baseAttr, theme.foreground());

    int offset = 0;
    for (int idx = 0; idx < startLine; idx++) {
      offset += lines.get(idx).length() + 1;
    }
    for (int row = startLine; row < endLineExclusive && row < lexerCache.size(); row++) {
      int lineLen = lines.get(row).length();
      doc.setCharacterAttributes(offset, lineLen, baseAttr, true);
      for (Tokenizer.TokenSpan span : lexerCache.get(row).spans()) {
        SimpleAttributeSet attr = new SimpleAttributeSet();
        StyleConstants.setForeground(attr, theme.colorFor(span.kind()));
        if (span.kind() == Tokenizer.TokenKind.KEYWORD) {
          StyleConstants.setBold(attr, true);
        }
        doc.setCharacterAttributes(offset + span.startOffset(), span.length(), attr, true);
      }
      offset += lineLen + 1;
    }
  }

  private void clearSyntaxStyles() {
    StyledDocument doc = textPane.getStyledDocument();
    SimpleAttributeSet plain = new SimpleAttributeSet();
    StyleConstants.setForeground(plain, theme.foreground());
    doc.setCharacterAttributes(0, doc.getLength(), plain, true);
  }

  private void updateBracketHighlights() {
    var highlighter = textPane.getHighlighter();
    if (bracketHighlightTagA != null) {
      highlighter.removeHighlight(bracketHighlightTagA);
      bracketHighlightTagA = null;
    }
    if (bracketHighlightTagB != null) {
      highlighter.removeHighlight(bracketHighlightTagB);
      bracketHighlightTagB = null;
    }
    if (highlightingDisabledForSize) {
      return;
    }
    String text = currentText();
    int caret = textPane.getCaretPosition();
    int partner = EditorAlgorithms.findMatchingBracket(text, caret, language);
    if (partner < 0) {
      return;
    }
    int self =
        caret < text.length() && isBracketChar(text.charAt(caret))
            ? caret
            : Math.max(0, caret - 1);
    var painter = new DefaultHighlighter.DefaultHighlightPainter(theme.bracketMatch());
    try {
      bracketHighlightTagA = highlighter.addHighlight(self, self + 1, painter);
      bracketHighlightTagB = highlighter.addHighlight(partner, partner + 1, painter);
    } catch (BadLocationException ignored) {
      // Ignore transient highlight offsets.
    }
  }

  private static boolean isBracketChar(char ch) {
    return ch == '(' || ch == ')' || ch == '[' || ch == ']' || ch == '{' || ch == '}';
  }

  /** Applies updated {@link ThemePalette} and font size without modifying document content. */
  public void applyTheme(ThemePalette nextTheme, int fontSize) {
    this.theme = nextTheme;
    Font mono = new Font(Font.MONOSPACED, Font.PLAIN, fontSize);
    textPane.setFont(mono);
    textPane.setForeground(nextTheme.foreground());
    textPane.setCaretColor(nextTheme.caret());
    textPane.setBackground(nextTheme.background());
    scrollPane.getViewport().setBackground(nextTheme.background());
    gutter.updateThemeAndFont(nextTheme, mono);
    rehighlightFull();
    updateBracketHighlights();
  }

  /** Toggles line comments around active selection (`Ctrl+/`). */
  public void toggleCommentAtSelection() {
    int start = textPane.getSelectionStart();
    int end = textPane.getSelectionEnd();
    String updated = EditorAlgorithms.toggleLineComments(currentText(), start, end, language);
    replaceEntireText(updated);
    textPane.setCaretPosition(Math.min(start, updated.length()));
  }

  /** Replaces buffer text cleanly in one undoable-friendly update. */
  public void replaceEntireText(String nextText) {
    textPane.setText(nextText);
    rehighlightFull();
  }

  /** Moves caret to 1-based line number cleanly. */
  public void goToLine(int oneBasedLine) {
    Element root = textPane.getDocument().getDefaultRootElement();
    int idx = Math.max(0, Math.min(oneBasedLine - 1, root.getElementCount() - 1));
    textPane.setCaretPosition(root.getElement(idx).getStartOffset());
    textPane.requestFocusInWindow();
  }

  public JScrollPane scrollPane() {
    return scrollPane;
  }

  public JTextPane textPane() {
    return textPane;
  }

  public UndoManager undoManager() {
    return undoManager;
  }

  public Path filePath() {
    return filePath;
  }

  public void setFilePath(Path filePath) {
    this.filePath = filePath;
  }

  public LanguageDefinition language() {
    return language;
  }

  public void setLanguage(LanguageDefinition language) {
    this.language = language;
    rehighlightFull();
  }

  public boolean hasUtf8Bom() {
    return hasUtf8Bom;
  }

  public DocumentIO.EolStyle eolStyle() {
    return eolStyle;
  }

  public boolean isDirty() {
    return dirty;
  }

  public void markSaved(Path savedPath) {
    this.filePath = savedPath;
    this.dirty = false;
    this.ignoreSaveModFlag = true;
  }

  public boolean consumeSaveModFlag() {
    boolean flag = ignoreSaveModFlag;
    ignoreSaveModFlag = false;
    return flag;
  }

  public boolean isHighlightingDisabledForSize() {
    return highlightingDisabledForSize;
  }

  /** Returns clean normalized editor text. */
  public String currentText() {
    try {
      return textPane.getDocument().getText(0, textPane.getDocument().getLength());
    } catch (BadLocationException ex) {
      return textPane.getText();
    }
  }

  /** Tab display title including {@code *} marker when unsaved. */
  public String displayTitle() {
    String base =
        filePath == null || filePath.getFileName() == null
            ? "Untitled"
            : filePath.getFileName().toString();
    return dirty ? base + " *" : base;
  }

  /** Returns 1-based line/column status text for footer. */
  public String cursorStatus() {
    int caret = textPane.getCaretPosition();
    Element root = textPane.getDocument().getDefaultRootElement();
    int lineIdx = root.getElementIndex(caret);
    int col = caret - root.getElement(lineIdx).getStartOffset() + 1;
    return String.format(
        "Ln %d, Col %d | %s | %s%s | %s",
        lineIdx + 1,
        col,
        language.name(),
        eolStyle,
        hasUtf8Bom ? " (BOM)" : "",
        highlightingDisabledForSize ? "Plain (>1MB)" : "Highlighted");
  }
}
