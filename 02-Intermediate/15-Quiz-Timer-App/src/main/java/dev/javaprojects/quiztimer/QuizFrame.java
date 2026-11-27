package dev.javaprojects.quiztimer;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.Serial;
import java.time.Clock;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.SpinnerNumberModel;
import javax.swing.Timer;
import javax.swing.table.DefaultTableModel;

/**
 * Swing desktop interface providing quiz setup, live countdown progress bar, option buttons,
 * single-use lifelines, post-quiz answer review table, and SQLite attempt history.
 */
public final class QuizFrame extends JFrame {
  @Serial private static final long serialVersionUID = 1L;

  private static final String CARD_SETUP = "setup";
  private static final String CARD_PLAY = "play";
  private static final String CARD_REVIEW = "review";
  private static final DateTimeFormatter TS_FMT =
      DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneOffset.UTC);

  private final transient List<Question> questionPool;
  private final transient HistoryStore historyStore;
  private final transient Clock clock;
  private final transient Random random;

  private final CardLayout cardLayout = new CardLayout();
  private final JPanel rootPanel = new JPanel(cardLayout);

  private final JComboBox<String> categoryBox = new JComboBox<>();
  private final JComboBox<String> difficultyBox =
      new JComboBox<>(new String[] {"ALL", "EASY", "MEDIUM", "HARD"});
  private final JSpinner countSpinner = new JSpinner(new SpinnerNumberModel(10, 1, 40, 1));
  private final JSpinner perQuestionSpinner =
      new JSpinner(new SpinnerNumberModel(30, 10, 120, 5));
  private final JCheckBox overallLimitCheck = new JCheckBox("Overall quiz limit (seconds)");
  private final JSpinner overallLimitSpinner =
      new JSpinner(new SpinnerNumberModel(300, 30, 3600, 30));

  private final JLabel progressLabel = new JLabel("Question 1 / 10");
  private final JLabel scoreLabel = new JLabel("Score: 0");
  private final JLabel streakLabel = new JLabel("Streak: 0");
  private final JLabel overallLabel = new JLabel("Overall: --");
  private final JProgressBar countdownBar = new JProgressBar(0, 30);
  private final JTextArea promptArea = new JTextArea();
  private final transient List<JButton> optionButtons = new ArrayList<>(4);
  private final JButton fiftyFiftyButton = new JButton("50/50");
  private final JButton extraTimeButton = new JButton("+10s");
  private final JLabel feedbackLabel = new JLabel("Select an answer before time runs out.");

  private final JLabel summaryLabel = new JLabel();
  private final DefaultTableModel reviewTableModel =
      new DefaultTableModel(
          new Object[] {"#", "Prompt", "Your Answer", "Correct Answer", "Result", "Pts"}, 0) {
        @Serial private static final long serialVersionUID = 1L;

        @Override
        public boolean isCellEditable(int row, int column) {
          return false;
        }
      };
  private final DefaultTableModel historyTableModel =
      new DefaultTableModel(
          new Object[] {"Played (UTC)", "Category", "Difficulty", "Correct", "Score", "Max Streak"},
          0) {
        @Serial private static final long serialVersionUID = 1L;

        @Override
        public boolean isCellEditable(int row, int column) {
          return false;
        }
      };

  private final Timer swingTimer;
  private transient QuizSession activeSession;
  private String currentCard = CARD_SETUP;

  /** Constructs the Quiz Timer window backed by bundled questions and SQLite history. */
  public QuizFrame(
      List<Question> questionPool, HistoryStore historyStore, Clock clock, Random random) {
    super("Quiz Timer App");
    this.questionPool = List.copyOf(Objects.requireNonNull(questionPool, "questionPool"));
    this.historyStore = Objects.requireNonNull(historyStore, "historyStore");
    this.clock = Objects.requireNonNull(clock, "clock");
    this.random = Objects.requireNonNull(random, "random");
    this.swingTimer = new Timer(200, event -> onTimerTick());

    setDefaultCloseOperation(DISPOSE_ON_CLOSE);
    setPreferredSize(new Dimension(880, 620));

    rootPanel.add(buildSetupPanel(), CARD_SETUP);
    rootPanel.add(buildPlayPanel(), CARD_PLAY);
    rootPanel.add(buildReviewPanel(), CARD_REVIEW);
    setContentPane(rootPanel);

    addWindowListener(
        new WindowAdapter() {
          @Override
          public void windowClosed(WindowEvent event) {
            swingTimer.stop();
          }
        });

    refreshHistoryTable();
    pack();
    setLocationRelativeTo(null);
  }

  private JPanel buildSetupPanel() {
    final JPanel panel = new JPanel(new BorderLayout(12, 12));
    panel.setBorder(BorderFactory.createEmptyBorder(20, 24, 20, 24));

    final JLabel title = new JLabel("Timed Quiz Setup");
    title.setFont(title.getFont().deriveFont(Font.BOLD, 22f));
    panel.add(title, BorderLayout.NORTH);

    Set<String> categories = new LinkedHashSet<>();
    categories.add("All");
    for (Question q : questionPool) {
      categories.add(q.category());
    }
    for (String cat : categories) {
      categoryBox.addItem(cat);
    }

    overallLimitSpinner.setEnabled(false);
    overallLimitCheck.addActionListener(
        event -> overallLimitSpinner.setEnabled(overallLimitCheck.isSelected()));

    final JPanel form = new JPanel(new GridBagLayout());
    final GridBagConstraints gbc = new GridBagConstraints();
    gbc.insets = new Insets(6, 6, 6, 6);
    gbc.anchor = GridBagConstraints.WEST;
    gbc.fill = GridBagConstraints.HORIZONTAL;

    gbc.gridx = 0;
    gbc.gridy = 0;
    form.add(new JLabel("Category:"), gbc);
    gbc.gridx = 1;
    form.add(categoryBox, gbc);

    gbc.gridx = 0;
    gbc.gridy = 1;
    form.add(new JLabel("Difficulty:"), gbc);
    gbc.gridx = 1;
    form.add(difficultyBox, gbc);

    gbc.gridx = 0;
    gbc.gridy = 2;
    form.add(new JLabel("Questions (1..40):"), gbc);
    gbc.gridx = 1;
    form.add(countSpinner, gbc);

    gbc.gridx = 0;
    gbc.gridy = 3;
    form.add(new JLabel("Seconds per question (10..120):"), gbc);
    gbc.gridx = 1;
    form.add(perQuestionSpinner, gbc);

    gbc.gridx = 0;
    gbc.gridy = 4;
    form.add(overallLimitCheck, gbc);
    gbc.gridx = 1;
    form.add(overallLimitSpinner, gbc);

    panel.add(form, BorderLayout.CENTER);

    final JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT));
    final JButton viewHistoryButton = new JButton("View History");
    viewHistoryButton.addActionListener(
        event -> {
          refreshHistoryTable();
          summaryLabel.setText("Previous Quiz Attempts");
          reviewTableModel.setRowCount(0);
          showCard(CARD_REVIEW);
        });
    final JButton startButton = new JButton("Start Quiz");
    startButton.addActionListener(event -> startQuizFromSetup());
    actions.add(viewHistoryButton);
    actions.add(startButton);
    panel.add(actions, BorderLayout.SOUTH);
    return panel;
  }

  private JPanel buildPlayPanel() {
    final JPanel panel = new JPanel(new BorderLayout(12, 12));
    panel.setBorder(BorderFactory.createEmptyBorder(16, 20, 16, 20));

    final JPanel topBar = new JPanel(new BorderLayout(8, 8));
    final JPanel stats = new JPanel(new GridLayout(1, 4, 8, 0));
    progressLabel.setFont(progressLabel.getFont().deriveFont(Font.BOLD));
    scoreLabel.setFont(scoreLabel.getFont().deriveFont(Font.BOLD));
    stats.add(progressLabel);
    stats.add(scoreLabel);
    stats.add(streakLabel);
    stats.add(overallLabel);
    topBar.add(stats, BorderLayout.NORTH);

    countdownBar.setStringPainted(true);
    countdownBar.setPreferredSize(new Dimension(200, 26));
    topBar.add(countdownBar, BorderLayout.SOUTH);
    panel.add(topBar, BorderLayout.NORTH);

    final JPanel center = new JPanel(new BorderLayout(12, 12));
    promptArea.setEditable(false);
    promptArea.setLineWrap(true);
    promptArea.setWrapStyleWord(true);
    promptArea.setFont(promptArea.getFont().deriveFont(Font.PLAIN, 17f));
    promptArea.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
    center.add(new JScrollPane(promptArea), BorderLayout.NORTH);

    final JPanel optionsGrid = new JPanel(new GridLayout(2, 2, 10, 10));
    for (int index = 0; index < 4; index++) {
      final int optionIndex = index;
      final JButton btn = new JButton();
      btn.setFont(btn.getFont().deriveFont(14f));
      btn.setFocusPainted(false);
      btn.addActionListener(event -> submitOption(optionIndex));
      optionButtons.add(btn);
      optionsGrid.add(btn);
    }
    center.add(optionsGrid, BorderLayout.CENTER);
    panel.add(center, BorderLayout.CENTER);

    final JPanel bottom = new JPanel(new BorderLayout(8, 8));
    final JPanel lifelines = new JPanel(new FlowLayout(FlowLayout.LEFT));
    fiftyFiftyButton.addActionListener(event -> activateFiftyFifty());
    extraTimeButton.addActionListener(event -> activateExtraTime());
    lifelines.add(fiftyFiftyButton);
    lifelines.add(extraTimeButton);
    bottom.add(lifelines, BorderLayout.WEST);

    feedbackLabel.setForeground(new Color(45, 75, 115));
    bottom.add(feedbackLabel, BorderLayout.CENTER);
    panel.add(bottom, BorderLayout.SOUTH);
    return panel;
  }

  private JPanel buildReviewPanel() {
    final JPanel panel = new JPanel(new BorderLayout(10, 10));
    panel.setBorder(BorderFactory.createEmptyBorder(16, 20, 16, 20));

    summaryLabel.setFont(summaryLabel.getFont().deriveFont(Font.BOLD, 16f));
    panel.add(summaryLabel, BorderLayout.NORTH);

    final JTable reviewTable = new JTable(reviewTableModel);
    final JTable historyTable = new JTable(historyTableModel);
    final JSplitPane split =
        new JSplitPane(
            JSplitPane.VERTICAL_SPLIT,
            new JScrollPane(reviewTable),
            new JScrollPane(historyTable));
    split.setResizeWeight(0.62);
    panel.add(split, BorderLayout.CENTER);

    final JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT));
    final JButton backButton = new JButton("New Quiz");
    backButton.addActionListener(event -> showCard(CARD_SETUP));
    actions.add(backButton);
    panel.add(actions, BorderLayout.SOUTH);
    return panel;
  }

  void startQuizFromSetup() {
    String category = String.valueOf(categoryBox.getSelectedItem());
    String difficulty = String.valueOf(difficultyBox.getSelectedItem());
    int count = ((Number) countSpinner.getValue()).intValue();
    int perQuestion = ((Number) perQuestionSpinner.getValue()).intValue();
    Integer overall =
        overallLimitCheck.isSelected()
            ? ((Number) overallLimitSpinner.getValue()).intValue()
            : null;
    try {
      activeSession =
          new QuizSession(
              questionPool, category, difficulty, count, perQuestion, overall, clock, random);
      feedbackLabel.setText("Quiz started! Answer quickly for time and streak bonuses.");
      showCard(CARD_PLAY);
      refreshPlayView();
      swingTimer.start();
    } catch (QuizException ex) {
      JOptionPane.showMessageDialog(
          this, ex.getMessage(), "Quiz Setup", JOptionPane.WARNING_MESSAGE);
    }
  }

  private void submitOption(int optionIndex) {
    if (activeSession == null || activeSession.isFinished()) {
      return;
    }
    QuizSession.AnswerOutcome outcome = activeSession.submitAnswer(optionIndex);
    feedbackLabel.setText(
        outcome.correct()
            ? "Correct! +" + outcome.pointsEarned() + " pts (streak " + outcome.currentStreak()
                + ")"
            : "Incorrect (0 pts). Streak reset.");
    if (activeSession.isFinished()) {
      completeQuiz();
    } else {
      refreshPlayView();
    }
  }

  private void activateFiftyFifty() {
    if (activeSession == null || activeSession.isFinished() || activeSession.isFiftyFiftyUsed()) {
      return;
    }
    activeSession.useFiftyFifty();
    feedbackLabel.setText("50/50 lifeline used: two incorrect options removed.");
    refreshPlayView();
  }

  private void activateExtraTime() {
    if (activeSession == null || activeSession.isFinished() || activeSession.isExtraTimeUsed()) {
      return;
    }
    activeSession.useExtraTenSeconds();
    feedbackLabel.setText("+10 seconds added to this question.");
    refreshPlayView();
  }

  private void onTimerTick() {
    if (activeSession == null) {
      swingTimer.stop();
      return;
    }
    boolean changed = activeSession.tick();
    if (activeSession.isFinished()) {
      completeQuiz();
      return;
    }
    if (changed) {
      feedbackLabel.setText("Time expired on previous question (counted as wrong).");
    }
    refreshPlayView();
  }

  private void refreshPlayView() {
    if (activeSession == null || activeSession.isFinished()) {
      return;
    }
    final QuizSession.ShuffledQuestion current = activeSession.currentQuestion();
    progressLabel.setText(
        "Question "
            + activeSession.currentQuestionNumber()
            + " / "
            + activeSession.questionCount());
    scoreLabel.setText("Score: " + activeSession.totalScore());
    streakLabel.setText("Streak: " + activeSession.currentStreak());
    Integer overallLeft = activeSession.remainingOverallSeconds();
    overallLabel.setText(
        overallLeft == null ? "Overall: Unlimited" : "Overall: " + overallLeft + "s");

    int budget = activeSession.currentQuestionBudgetSeconds();
    int left = activeSession.remainingQuestionSeconds();
    countdownBar.setMaximum(budget);
    countdownBar.setValue(Math.min(budget, left));
    countdownBar.setString(left + " s left");

    promptArea.setText(
        "[" + current.source().category() + " | " + current.source().difficulty() + "]\n\n"
            + current.source().prompt());
    promptArea.setCaretPosition(0);

    Set<Integer> eliminated = activeSession.eliminatedOptions();
    for (int index = 0; index < 4; index++) {
      JButton btn = optionButtons.get(index);
      char letter = (char) ('A' + index);
      boolean hidden = eliminated.contains(index);
      btn.setEnabled(!hidden);
      btn.setText(
          hidden ? letter + ": [eliminated]" : letter + ": " + current.options().get(index));
    }
    fiftyFiftyButton.setEnabled(!activeSession.isFiftyFiftyUsed());
    extraTimeButton.setEnabled(!activeSession.isExtraTimeUsed());
  }

  private void completeQuiz() {
    swingTimer.stop();
    if (activeSession == null) {
      return;
    }
    historyStore.recordSession(activeSession);
    summaryLabel.setText(
        String.format(
            "Final Score: %d | Correct: %d/%d | Max Streak: %d%s",
            activeSession.totalScore(),
            activeSession.correctCount(),
            activeSession.questionCount(),
            activeSession.maxStreak(),
            activeSession.isEndedByOverallLimit() ? " (overall limit reached)" : ""));
    reviewTableModel.setRowCount(0);
    int number = 1;
    for (QuizSession.ReviewEntry entry : activeSession.reviewEntries()) {
      String yours =
          entry.timedOut() || entry.selectedIndex() == null
              ? "TIMED OUT"
              : entry.options().get(entry.selectedIndex());
      String correct = entry.options().get(entry.correctIndex());
      reviewTableModel.addRow(
          new Object[] {
            number++,
            entry.prompt(),
            yours,
            correct,
            entry.correct() ? "CORRECT" : "WRONG",
            entry.pointsEarned()
          });
    }
    refreshHistoryTable();
    showCard(CARD_REVIEW);
  }

  private void refreshHistoryTable() {
    historyTableModel.setRowCount(0);
    for (HistoryStore.QuizAttempt attempt : historyStore.listRecent(30)) {
      historyTableModel.addRow(
          new Object[] {
            TS_FMT.format(attempt.playedAt()),
            attempt.category(),
            attempt.difficulty(),
            attempt.correctCount() + "/" + attempt.totalQuestions(),
            attempt.totalScore(),
            attempt.maxStreak()
          });
    }
  }

  private void showCard(String card) {
    currentCard = card;
    cardLayout.show(rootPanel, card);
  }

  String currentCardName() {
    return currentCard;
  }

  String currentQuestionText() {
    return progressLabel.getText();
  }
}
