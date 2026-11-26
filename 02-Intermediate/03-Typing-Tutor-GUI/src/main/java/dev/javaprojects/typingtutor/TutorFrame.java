package dev.javaprojects.typingtutor;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.time.Clock;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.JTextPane;
import javax.swing.Timer;
import javax.swing.text.BadLocationException;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;

/** Swing GUI typing tutor displaying live colored character feedback and keyboard guide. */
public final class TutorFrame extends JFrame {
  private static final long serialVersionUID = 1L;

  private final transient List<Lesson> lessons;
  private final transient ProgressStore progressStore;
  private final transient Clock clock;
  private final boolean showCompletionDialog;

  private final JTextField userField = new JTextField("learner", 10);
  private final JComboBox<String> lessonSelector = new JComboBox<>();
  private final JCheckBox backspaceCheck = new JCheckBox("Allow Backspace", true);
  private final JButton pauseButton = new JButton("Pause");
  private final JButton restartButton = new JButton("Restart");

  private final JTextPane promptPane = new JTextPane();
  private final JLabel metricsLabel =
      new JLabel("WPM: 0.0 | Accuracy: 100.0% | Errors: 0 | Best: --");
  private final KeyboardPanel keyboardPanel = new KeyboardPanel();
  private final transient Timer refreshTimer;

  private transient TypingSession session;
  private boolean resultSaved;

  /** Creates an interactive Typing Tutor window with completion popups enabled. */
  public TutorFrame(List<Lesson> lessons, ProgressStore progressStore, Clock clock) {
    this(lessons, progressStore, clock, true);
  }

  /** Creates a Typing Tutor window (allowing headless/EDT tests to disable modal dialogs). */
  public TutorFrame(
      List<Lesson> lessons,
      ProgressStore progressStore,
      Clock clock,
      boolean showCompletionDialog) {
    super("Typing Tutor");
    this.lessons = List.copyOf(Objects.requireNonNull(lessons, "lessons must not be null"));
    if (this.lessons.isEmpty()) {
      throw new TypingTutorException("At least one lesson is required");
    }
    this.progressStore = Objects.requireNonNull(progressStore, "progressStore must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.showCompletionDialog = showCompletionDialog;

    setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
    setLayout(new BorderLayout(10, 10));
    buildLayout();
    this.refreshTimer = new Timer(200, e -> refreshMetricsAndUi());

    addWindowListener(
        new WindowAdapter() {
          @Override
          public void windowClosed(WindowEvent e) {
            refreshTimer.stop();
          }
        });

    startLesson(0);
    pack();
    setLocationRelativeTo(null);
  }

  /** Starts the background UI metrics refresh timer. */
  public void startUiTimer() {
    refreshTimer.start();
  }

  /** Processes a typed character directly (used both by KeyListener and EDT UI tests). */
  public void handleTypedCharacter(char ch) {
    if (ch == '\b') {
      session.backspace();
    } else if (!Character.isISOControl(ch)) {
      session.typeChar(ch);
    }
    refreshAll();
  }

  /** Returns the current live metrics status string. */
  public String metricsText() {
    return metricsLabel.getText();
  }

  /** Returns the active typing session (primarily for UI tests). */
  public TypingSession activeSession() {
    return session;
  }

  private void buildLayout() {
    JPanel topBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 6));
    topBar.setBorder(BorderFactory.createEmptyBorder(6, 10, 0, 10));
    topBar.add(new JLabel("User:"));
    topBar.add(userField);
    topBar.add(new JLabel("Lesson:"));
    for (Lesson lesson : lessons) {
      lessonSelector.addItem(lesson.title() + " (" + lesson.category() + ")");
    }
    lessonSelector.addActionListener(
        e -> {
          int idx = lessonSelector.getSelectedIndex();
          if (idx >= 0) {
            startLesson(idx);
          }
        });
    topBar.add(lessonSelector);
    backspaceCheck.addActionListener(
        e -> {
          if (session != null) {
            session.setAllowBackspace(backspaceCheck.isSelected());
          }
          promptPane.requestFocusInWindow();
        });
    topBar.add(backspaceCheck);
    pauseButton.addActionListener(e -> togglePause());
    restartButton.addActionListener(
        e -> startLesson(Math.max(0, lessonSelector.getSelectedIndex())));
    topBar.add(pauseButton);
    topBar.add(restartButton);
    add(topBar, BorderLayout.NORTH);

    promptPane.setEditable(false);
    promptPane.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 22));
    promptPane.setBorder(BorderFactory.createEmptyBorder(14, 16, 14, 16));
    promptPane.setFocusTraversalKeysEnabled(false);
    promptPane.addKeyListener(
        new KeyAdapter() {
          @Override
          public void keyTyped(KeyEvent e) {
            handleTypedCharacter(e.getKeyChar());
          }
        });

    JPanel center = new JPanel(new BorderLayout(8, 8));
    center.setBorder(BorderFactory.createEmptyBorder(4, 12, 4, 12));
    center.add(new JScrollPane(promptPane), BorderLayout.CENTER);
    metricsLabel.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 14));
    center.add(metricsLabel, BorderLayout.SOUTH);
    add(center, BorderLayout.CENTER);

    add(keyboardPanel, BorderLayout.SOUTH);
  }

  private void togglePause() {
    if (session == null) {
      return;
    }
    if (session.state() == TypingSession.State.RUNNING) {
      session.pause();
      pauseButton.setText("Resume");
    } else if (session.state() == TypingSession.State.PAUSED) {
      session.resume();
      pauseButton.setText("Pause");
    }
    refreshAll();
    promptPane.requestFocusInWindow();
  }

  private void startLesson(int index) {
    Lesson lesson = lessons.get(index);
    session = new TypingSession(lesson, clock, backspaceCheck.isSelected());
    resultSaved = false;
    pauseButton.setText("Pause");
    refreshAll();
    promptPane.requestFocusInWindow();
  }

  private void refreshAll() {
    renderStyledPrompt();
    if (session.state() == TypingSession.State.COMPLETED) {
      keyboardPanel.setNextChar(null);
      if (!resultSaved) {
        resultSaved = true;
        saveCompletion();
      }
    } else if (session.cursor() < session.lesson().text().length()) {
      keyboardPanel.setNextChar(session.lesson().text().charAt(session.cursor()));
    }
    refreshMetricsAndUi();
  }

  private void refreshMetricsAndUi() {
    if (session == null) {
      return;
    }
    String bestSummary = loadBestSummary();
    metricsLabel.setText(
        String.format(
            Locale.ROOT,
            "WPM: %.1f (target %d) | Accuracy: %.1f%% | Errors: %d | State: %s | %s",
            session.wpm(),
            session.lesson().targetWpm(),
            session.accuracy(),
            session.errorKeystrokes(),
            session.state(),
            bestSummary));
  }

  private String loadBestSummary() {
    String user = currentUser();
    return progressStore
        .find(user, session.lesson().id())
        .map(
            r ->
                String.format(
                    Locale.ROOT,
                    "Best: %.1f WPM (%.1f%%, %d*)",
                    r.bestWpm(),
                    r.bestAccuracy(),
                    r.bestStars()))
        .orElse("Best: --");
  }

  private void saveCompletion() {
    ProgressStore.ProgressRecord saved =
        progressStore.recordCompletion(
            currentUser(),
            session.lesson().id(),
            session.wpm(),
            session.accuracy(),
            session.stars(),
            clock.instant());
    if (showCompletionDialog) {
      String msg =
          String.format(
              Locale.ROOT,
              "Lesson Complete!%nWPM: %.1f (Best %.1f)%nAccuracy: %.1f%%%nStars: %d / 3",
              session.wpm(),
              saved.bestWpm(),
              session.accuracy(),
              session.stars());
      JOptionPane.showMessageDialog(this, msg, "Lesson Finished", JOptionPane.INFORMATION_MESSAGE);
    }
  }

  private String currentUser() {
    String raw = userField.getText().trim();
    return raw.isEmpty() ? "learner" : raw;
  }

  private void renderStyledPrompt() {
    StyledDocument doc = promptPane.getStyledDocument();
    try {
      doc.remove(0, doc.getLength());
      String text = session.lesson().text();
      List<TypingSession.CharState> states = session.charStates();
      for (int i = 0; i < text.length(); i++) {
        SimpleAttributeSet attrs = new SimpleAttributeSet();
        TypingSession.CharState st = states.get(i);
        switch (st) {
          case CORRECT -> StyleConstants.setForeground(attrs, new Color(22, 163, 74));
          case WRONG -> {
            StyleConstants.setForeground(attrs, new Color(220, 38, 38));
            StyleConstants.setBackground(attrs, new Color(254, 226, 226));
          }
          case CURRENT -> {
            StyleConstants.setForeground(attrs, new Color(15, 23, 42));
            StyleConstants.setUnderline(attrs, true);
            StyleConstants.setBold(attrs, true);
          }
          case PENDING -> StyleConstants.setForeground(attrs, new Color(100, 116, 139));
          default -> {}
        }
        doc.insertString(doc.getLength(), String.valueOf(text.charAt(i)), attrs);
      }
    } catch (BadLocationException ex) {
      throw new TypingTutorException("Failed to render styled lesson text", ex);
    }
  }
}
