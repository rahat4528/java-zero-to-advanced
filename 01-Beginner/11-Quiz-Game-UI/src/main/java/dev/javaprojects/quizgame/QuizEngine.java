package dev.javaprojects.quizgame;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Random;
import java.util.Set;

/** Pure finite-state quiz engine managing question selection, shuffling, scoring, and progress. */
public final class QuizEngine {
  /** Category label representing all categories combined. */
  public static final String ALL_CATEGORIES = "All Categories";

  private final List<Question> questionBank;
  private String playerName = "Player";
  private String selectedCategory = ALL_CATEGORIES;
  private List<Question> activeQuestions = List.of();
  private int currentIndex;
  private int score;
  private boolean currentAnswered;
  private boolean finished;

  /** Creates a quiz engine backed by {@code questionBank}. */
  public QuizEngine(List<Question> questionBank) {
    Objects.requireNonNull(questionBank, "questionBank must not be null");
    if (questionBank.isEmpty()) {
      throw new QuizException("Question bank cannot be empty");
    }
    this.questionBank = List.copyOf(questionBank);
  }

  /** Returns distinct category labels present in the question bank. */
  public List<String> availableCategories() {
    Set<String> cats = new LinkedHashSet<>();
    for (Question q : questionBank) {
      cats.add(q.category());
    }
    return List.copyOf(cats);
  }

  /** Returns how many questions match {@code category} (or total for {@link #ALL_CATEGORIES}). */
  public int countForCategory(String category) {
    if (category == null || ALL_CATEGORIES.equalsIgnoreCase(category.trim())) {
      return questionBank.size();
    }
    String needle = category.trim().toLowerCase(Locale.ROOT);
    int count = 0;
    for (Question q : questionBank) {
      if (q.category().toLowerCase(Locale.ROOT).equals(needle)) {
        count++;
      }
    }
    return count;
  }

  /** Starts a new quiz with shuffled questions and shuffled answer options. */
  public void startQuiz(
      String playerName, String category, int requestedCount, Random random) {
    Objects.requireNonNull(random, "random must not be null");
    String cleanName = playerName == null ? "" : playerName.trim();
    if (cleanName.isEmpty()) {
      throw new QuizException("Player name is required");
    }
    if (requestedCount <= 0) {
      throw new QuizException("Question count must be at least 1");
    }

    String chosenCat =
        (category == null || category.trim().isEmpty()) ? ALL_CATEGORIES : category.trim();
    List<Question> pool = new ArrayList<>();
    for (Question q : questionBank) {
      if (ALL_CATEGORIES.equalsIgnoreCase(chosenCat)
          || q.category().equalsIgnoreCase(chosenCat)) {
        pool.add(q);
      }
    }
    if (pool.isEmpty()) {
      throw new QuizException("No questions available for category: " + chosenCat);
    }

    Collections.shuffle(pool, random);
    int count = Math.min(requestedCount, pool.size());
    List<Question> prepared = new ArrayList<>(count);
    for (int i = 0; i < count; i++) {
      prepared.add(pool.get(i).withShuffledOptions(random));
    }

    this.playerName = cleanName;
    this.selectedCategory = chosenCat;
    this.activeQuestions = List.copyOf(prepared);
    this.currentIndex = 0;
    this.score = 0;
    this.currentAnswered = false;
    this.finished = false;
  }

  /** Submits an option selection (0–3) for the active question and updates score once. */
  public AnswerFeedback submitAnswer(int optionIndex) {
    ensureActive();
    if (currentAnswered) {
      throw new QuizException("Current question was already answered");
    }
    if (optionIndex < 0 || optionIndex > 3) {
      throw new QuizException("Option index must be between 0 and 3");
    }
    Question q = activeQuestions.get(currentIndex);
    boolean correct = optionIndex == q.answerIndex();
    if (correct) {
      score++;
    }
    currentAnswered = true;
    return new AnswerFeedback(correct, optionIndex, q.answerIndex());
  }

  /** Advances to the next question or marks the quiz finished after the final question. */
  public void nextQuestion() {
    ensureActive();
    if (!currentAnswered) {
      throw new QuizException("Answer the current question before moving on");
    }
    if (currentIndex + 1 >= activeQuestions.size()) {
      finished = true;
    } else {
      currentIndex++;
      currentAnswered = false;
    }
  }

  /** Returns the current question while the quiz is active. */
  public Question currentQuestion() {
    ensureActive();
    return activeQuestions.get(currentIndex);
  }

  /** Returns zero-based index of the active question. */
  public int currentIndex() {
    return currentIndex;
  }

  /** Returns total number of questions in the current quiz run. */
  public int totalQuestions() {
    return activeQuestions.size();
  }

  /** Returns current score. */
  public int score() {
    return score;
  }

  /** Returns player name for the active quiz. */
  public String playerName() {
    return playerName;
  }

  /** Returns selected category for the active quiz. */
  public String selectedCategory() {
    return selectedCategory;
  }

  /** Returns {@code true} if the current question has been answered. */
  public boolean isCurrentAnswered() {
    return currentAnswered;
  }

  /** Returns {@code true} when all questions have been completed. */
  public boolean isFinished() {
    return finished;
  }

  /** Returns percentage score rounded to 1 decimal place. */
  public double percentage() {
    if (activeQuestions.isEmpty()) {
      return 0.0;
    }
    return BigDecimal.valueOf(score * 100.0 / activeQuestions.size())
        .setScale(1, RoundingMode.HALF_UP)
        .doubleValue();
  }

  /** Returns a result feedback message scaled to the achieved percentage. */
  public String resultMessage() {
    double pct = percentage();
    if (pct >= 90.0) {
      return "Outstanding mastery!";
    }
    if (pct >= 70.0) {
      return "Great job!";
    }
    if (pct >= 50.0) {
      return "Good effort — keep practicing!";
    }
    return "Keep studying and try another round!";
  }

  private void ensureActive() {
    if (activeQuestions.isEmpty() || finished) {
      throw new QuizException("No active question in progress");
    }
  }

  /** Instant feedback emitted after selecting an answer option. */
  public record AnswerFeedback(boolean correct, int selectedIndex, int correctIndex) {}
}
