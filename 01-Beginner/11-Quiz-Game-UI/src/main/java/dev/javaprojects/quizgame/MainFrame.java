package dev.javaprojects.quizgame;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Random;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingConstants;
import javax.swing.table.DefaultTableModel;

/**
 * Swing window presenting Start, Question (progress bar + 4 color-coded buttons), and Score + Top
 * 10 High-Score screens.
 */
public final class MainFrame extends JFrame {
  private static final long serialVersionUID = 1L;
  private static final System.Logger LOGGER = System.getLogger(MainFrame.class.getName());
  private static final Color CORRECT_BG = new Color(46, 125, 50);
  private static final Color WRONG_BG = new Color(198, 40, 40);

  private final transient QuizEngine engine;
  private final transient HighScoreStore scoreStore;
  private final transient Random random;
  private final transient Clock clock;

  private final CardLayout cards = new CardLayout();
  private final JPanel cardPanel = new JPanel(cards);

  private final JTextField nameField = new JTextField("Alex", 16);
  private final JComboBox<String> categoryBox = new JComboBox<>();
  private final JSpinner countSpinner = new JSpinner(new SpinnerNumberModel(5, 1, 30, 1));

  private final JProgressBar progressBar = new JProgressBar();
  private final JLabel statusLabel = new JLabel("", SwingConstants.LEFT);
  private final JLabel questionLabel = new JLabel("", SwingConstants.CENTER);
  private final JButton[] optionButtons = new JButton[4];
  private final JButton nextButton = new JButton("Next");
  private final Color defaultButtonBg;
  private final Color defaultButtonFg;

  private final JLabel finalScoreLabel = new JLabel("", SwingConstants.CENTER);
  private final JLabel finalMessageLabel = new JLabel("", SwingConstants.CENTER);
  private final DefaultTableModel highScoreModel =
      new DefaultTableModel(new String[] {"Rank", "Player", "Category", "Score", "%"}, 0) {
        private static final long serialVersionUID = 1L;

        @Override
        public boolean isCellEditable(int row, int column) {
          return false;
        }
      };

  private String activeCard = "START";

  /** Creates the Swing quiz frame with injectable question bank, store, random, and clock. */
  public MainFrame(
      List<Question> questions, Path highScorePath, Random random, Clock clock) {
    super("Quiz Game UI");
    this.engine = new QuizEngine(questions);
    this.scoreStore = new HighScoreStore(Objects.requireNonNull(highScorePath));
    this.random = Objects.requireNonNull(random, "random must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");

    setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
    JButton probe = new JButton();
    this.defaultButtonBg = probe.getBackground();
    this.defaultButtonFg = probe.getForeground();

    buildStartCard();
    buildQuizCard();
    buildScoreCard();

    setContentPane(cardPanel);
    refreshHighScores();
    pack();
    setSize(680, 480);
    setLocationRelativeTo(null);
  }

  /** Starts a quiz directly from given inputs (used by UI and smoke tests). */
  public void startQuiz(String playerName, String category, int questionCount) {
    nameField.setText(playerName);
    categoryBox.setSelectedItem(category);
    countSpinner.setValue(questionCount);
    beginQuizFromControls();
  }

  /** Simulates clicking option button {@code index} (0–3). */
  public void chooseOption(int index) {
    optionButtons[index].doClick();
  }

  /** Simulates clicking the Next/Finish button. */
  public void clickNext() {
    nextButton.doClick();
  }

  /** Returns {@code true} when currently displaying the final score screen. */
  public boolean isOnScoreScreen() {
    return "SCORE".equals(activeCard);
  }

  /** Returns the summary score label text. */
  public String scoreSummaryText() {
    return finalScoreLabel.getText();
  }

  /** Returns the current top-10 table row count. */
  public int highScoreRowCount() {
    return highScoreModel.getRowCount();
  }

  private void buildStartCard() {
    JPanel panel = new JPanel(new BorderLayout(12, 12));
    panel.setBorder(BorderFactory.createEmptyBorder(24, 32, 24, 32));

    JLabel title = new JLabel("Java 21 Quiz Challenge", SwingConstants.CENTER);
    title.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 24));
    panel.add(title, BorderLayout.NORTH);

    JPanel form = new JPanel(new GridLayout(3, 2, 10, 12));
    form.add(new JLabel("Player Name:"));
    form.add(nameField);
    form.add(new JLabel("Category:"));
    categoryBox.addItem(QuizEngine.ALL_CATEGORIES);
    for (String cat : engine.availableCategories()) {
      categoryBox.addItem(cat);
    }
    categoryBox.addActionListener(e -> syncMaxQuestions());
    form.add(categoryBox);
    form.add(new JLabel("Question Count:"));
    form.add(countSpinner);
    syncMaxQuestions();

    JPanel centerWrap = new JPanel(new BorderLayout(0, 16));
    centerWrap.add(form, BorderLayout.NORTH);
    JButton startBtn = new JButton("Start Quiz");
    startBtn.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 16));
    startBtn.addActionListener(e -> beginQuizFromControls());
    JPanel btnWrap = new JPanel(new FlowLayout(FlowLayout.CENTER));
    btnWrap.add(startBtn);
    centerWrap.add(btnWrap, BorderLayout.CENTER);
    panel.add(centerWrap, BorderLayout.CENTER);

    cardPanel.add(panel, "START");
  }

  private void buildQuizCard() {
    JPanel panel = new JPanel(new BorderLayout(12, 12));
    panel.setBorder(BorderFactory.createEmptyBorder(18, 24, 18, 24));

    JPanel top = new JPanel(new BorderLayout(8, 6));
    statusLabel.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 13));
    progressBar.setStringPainted(true);
    top.add(statusLabel, BorderLayout.NORTH);
    top.add(progressBar, BorderLayout.SOUTH);
    panel.add(top, BorderLayout.NORTH);

    questionLabel.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 17));
    panel.add(questionLabel, BorderLayout.CENTER);

    JPanel bottom = new JPanel(new BorderLayout(8, 12));
    JPanel optionsGrid = new JPanel(new GridLayout(2, 2, 10, 10));
    for (int i = 0; i < 4; i++) {
      final int idx = i;
      JButton btn = new JButton();
      btn.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 14));
      btn.setOpaque(true);
      btn.addActionListener(e -> onOptionClicked(idx));
      optionButtons[i] = btn;
      optionsGrid.add(btn);
    }
    bottom.add(optionsGrid, BorderLayout.CENTER);

    nextButton.setEnabled(false);
    nextButton.addActionListener(e -> onNextClicked());
    JPanel nextWrap = new JPanel(new FlowLayout(FlowLayout.RIGHT));
    nextWrap.add(nextButton);
    bottom.add(nextWrap, BorderLayout.SOUTH);
    panel.add(bottom, BorderLayout.SOUTH);

    cardPanel.add(panel, "QUIZ");
  }

  private void buildScoreCard() {
    JPanel panel = new JPanel(new BorderLayout(12, 12));
    panel.setBorder(BorderFactory.createEmptyBorder(20, 24, 20, 24));

    JPanel summary = new JPanel(new GridLayout(2, 1, 4, 4));
    finalScoreLabel.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 20));
    finalMessageLabel.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 15));
    summary.add(finalScoreLabel);
    summary.add(finalMessageLabel);
    panel.add(summary, BorderLayout.NORTH);

    JTable table = new JTable(highScoreModel);
    table.setFillsViewportHeight(true);
    panel.add(new JScrollPane(table), BorderLayout.CENTER);

    JButton playAgain = new JButton("Play Again");
    playAgain.addActionListener(
        e -> {
          activeCard = "START";
          cards.show(cardPanel, activeCard);
        });
    JPanel actions = new JPanel(new FlowLayout(FlowLayout.CENTER));
    actions.add(playAgain);
    panel.add(actions, BorderLayout.SOUTH);

    cardPanel.add(panel, "SCORE");
  }

  private void syncMaxQuestions() {
    String selected = Objects.toString(categoryBox.getSelectedItem(), QuizEngine.ALL_CATEGORIES);
    int available = Math.max(1, engine.countForCategory(selected));
    int currentVal = ((Number) countSpinner.getValue()).intValue();
    int clamped = Math.min(currentVal, available);
    countSpinner.setModel(new SpinnerNumberModel(clamped, 1, available, 1));
  }

  private void beginQuizFromControls() {
    String name = nameField.getText().trim();
    if (name.isEmpty()) {
      JOptionPane.showMessageDialog(
          this, "Please enter your name.", "Validation", JOptionPane.WARNING_MESSAGE);
      return;
    }
    String cat = Objects.toString(categoryBox.getSelectedItem(), QuizEngine.ALL_CATEGORIES);
    int count = ((Number) countSpinner.getValue()).intValue();
    engine.startQuiz(name, cat, count, random);
    renderCurrentQuestion();
    activeCard = "QUIZ";
    cards.show(cardPanel, activeCard);
  }

  private void renderCurrentQuestion() {
    Question q = engine.currentQuestion();
    int num = engine.currentIndex() + 1;
    int total = engine.totalQuestions();
    statusLabel.setText(
        "Question " + num + " of " + total + "  |  Score: " + engine.score()
            + "  |  Category: " + q.category());
    progressBar.setMaximum(total);
    progressBar.setValue(num - 1);
    questionLabel.setText("<html><div style='text-align:center;'>" + escapeHtml(q.prompt())
        + "</div></html>");

    for (int i = 0; i < 4; i++) {
      JButton btn = optionButtons[i];
      btn.setText((char) ('A' + i) + ". " + q.options().get(i));
      btn.setBackground(defaultButtonBg);
      btn.setForeground(defaultButtonFg);
      btn.setEnabled(true);
    }
    nextButton.setText(num == total ? "Finish" : "Next");
    nextButton.setEnabled(false);
  }

  private void onOptionClicked(int index) {
    if (engine.isCurrentAnswered()) {
      return;
    }
    QuizEngine.AnswerFeedback feedback = engine.submitAnswer(index);
    progressBar.setValue(engine.currentIndex() + 1);
    for (int i = 0; i < 4; i++) {
      optionButtons[i].setEnabled(false);
    }
    if (feedback.correct()) {
      optionButtons[index].setBackground(CORRECT_BG);
      optionButtons[index].setForeground(Color.WHITE);
    } else {
      optionButtons[index].setBackground(WRONG_BG);
      optionButtons[index].setForeground(Color.WHITE);
      optionButtons[feedback.correctIndex()].setBackground(CORRECT_BG);
      optionButtons[feedback.correctIndex()].setForeground(Color.WHITE);
    }
    nextButton.setEnabled(true);
  }

  private void onNextClicked() {
    engine.nextQuestion();
    if (!engine.isFinished()) {
      renderCurrentQuestion();
      return;
    }
    showScoreScreen();
  }

  private void showScoreScreen() {
    double pct = engine.percentage();
    finalScoreLabel.setText(
        String.format(
            Locale.ROOT,
            "%s scored %d / %d (%.1f%%)",
            engine.playerName(),
            engine.score(),
            engine.totalQuestions(),
            pct));
    finalMessageLabel.setText(engine.resultMessage());
    try {
      scoreStore.recordScore(
          new HighScoreStore.HighScoreEntry(
              engine.playerName(),
              engine.selectedCategory(),
              engine.score(),
              engine.totalQuestions(),
              pct,
              clock.instant()));
    } catch (IOException ex) {
      LOGGER.log(System.Logger.Level.WARNING, "Failed to persist high score", ex);
    }
    refreshHighScores();
    activeCard = "SCORE";
    cards.show(cardPanel, activeCard);
  }

  private void refreshHighScores() {
    highScoreModel.setRowCount(0);
    try {
      List<HighScoreStore.HighScoreEntry> top = scoreStore.loadTopTen();
      for (int i = 0; i < top.size(); i++) {
        HighScoreStore.HighScoreEntry row = top.get(i);
        highScoreModel.addRow(
            new Object[] {
              i + 1,
              row.playerName(),
              row.category(),
              row.score() + "/" + row.total(),
              String.format(Locale.ROOT, "%.1f%%", row.percentage())
            });
      }
    } catch (IOException ex) {
      LOGGER.log(System.Logger.Level.WARNING, "Failed to read high scores", ex);
    }
  }

  private static String escapeHtml(String text) {
    return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
  }
}
