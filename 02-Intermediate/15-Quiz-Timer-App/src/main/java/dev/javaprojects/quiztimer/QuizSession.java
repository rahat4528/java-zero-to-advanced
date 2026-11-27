package dev.javaprojects.quiztimer;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.random.RandomGenerator;

/**
 * Pure timed-quiz state machine supporting category/difficulty filtering, seeded question and
 * option shuffling, per-question and optional overall countdowns via an injected {@link Clock},
 * single-use lifelines (50/50 and +10s), streak scoring, and post-quiz review records.
 */
public final class QuizSession {
  /** Immutable shuffled view of a question whose {@code correctIndex} tracks option shuffling. */
  public record ShuffledQuestion(
      Question source, List<String> options, int correctIndex) {
    /** Ensures an unmodifiable defensive copy of the 4 shuffled options. */
    public ShuffledQuestion {
      Objects.requireNonNull(source, "source");
      options = List.copyOf(options);
    }
  }

  /** Outcome returned after answering, timing out, or expiring on a question. */
  public record AnswerOutcome(
      int questionIndex,
      boolean correct,
      boolean timedOut,
      int pointsEarned,
      int currentStreak,
      int totalScore,
      boolean sessionFinished) {}

  /** Per-question audit row shown on the post-quiz review screen. */
  public record ReviewEntry(
      String questionId,
      String category,
      String difficulty,
      String prompt,
      List<String> options,
      int correctIndex,
      Integer selectedIndex,
      boolean timedOut,
      boolean correct,
      int pointsEarned) {
    /** Creates an immutable defensive copy of question options. */
    public ReviewEntry {
      options = List.copyOf(options);
    }
  }

  private final Clock clock;
  private final RandomGenerator random;
  private final String category;
  private final String difficulty;
  private final int perQuestionSeconds;
  private final Integer overallLimitSeconds;
  private final List<ShuffledQuestion> questions;
  private final List<ReviewEntry> reviewEntries = new ArrayList<>();
  private final Instant sessionStart;
  private final Instant overallDeadline;

  private Instant questionStart;
  private Instant questionDeadline;
  private int currentIndex;
  private int totalScore;
  private int currentStreak;
  private int maxStreak;
  private int correctCount;
  private boolean fiftyFiftyUsed;
  private boolean extraTimeUsed;
  private Set<Integer> eliminatedOptions = Set.of();
  private boolean finished;
  private boolean endedByOverallLimit;

  /**
   * Builds and starts a new quiz session from the filtered and seeded-shuffled question pool.
   */
  public QuizSession(
      List<Question> pool,
      String category,
      String difficulty,
      int requestedCount,
      int perQuestionSeconds,
      Integer overallLimitSeconds,
      Clock clock,
      RandomGenerator random) {
    Objects.requireNonNull(pool, "pool");
    this.clock = Objects.requireNonNull(clock, "clock");
    this.random = Objects.requireNonNull(random, "random");
    if (requestedCount < 1) {
      throw new QuizException("Question count must be at least 1");
    }
    if (perQuestionSeconds < 10 || perQuestionSeconds > 120) {
      throw new QuizException("Per-question limit must be 10..120 seconds: " + perQuestionSeconds);
    }
    if (overallLimitSeconds != null && overallLimitSeconds < 10) {
      throw new QuizException("Overall limit must be >= 10 seconds: " + overallLimitSeconds);
    }
    this.category = category == null || category.isBlank() ? "All" : category.trim();
    this.difficulty = difficulty == null || difficulty.isBlank() ? "ALL" : difficulty.trim();
    this.perQuestionSeconds = perQuestionSeconds;
    this.overallLimitSeconds = overallLimitSeconds;

    final List<Question> filtered =
        new ArrayList<>(QuestionRepository.filter(pool, this.category, this.difficulty));
    if (filtered.isEmpty()) {
      throw new QuizException(
          "No questions matched category='" + this.category + "', difficulty='"
              + this.difficulty + "'");
    }
    shuffleList(filtered, this.random);
    int take = Math.min(requestedCount, filtered.size());
    final List<ShuffledQuestion> prepared = new ArrayList<>(take);
    for (int index = 0; index < take; index++) {
      prepared.add(shuffleQuestion(filtered.get(index), this.random));
    }
    this.questions = List.copyOf(prepared);
    this.sessionStart = clock.instant();
    this.overallDeadline =
        overallLimitSeconds == null ? null : sessionStart.plusSeconds(overallLimitSeconds);
    this.questionStart = sessionStart;
    this.questionDeadline = questionStart.plusSeconds(perQuestionSeconds);
  }

  private static void shuffleList(List<?> items, RandomGenerator rng) {
    for (int index = items.size() - 1; index > 0; index--) {
      int swapIndex = rng.nextInt(index + 1);
      Collections.swap(items, index, swapIndex);
    }
  }

  private static ShuffledQuestion shuffleQuestion(Question question, RandomGenerator rng) {
    List<Integer> order = new ArrayList<>(List.of(0, 1, 2, 3));
    shuffleList(order, rng);
    List<String> shuffledOptions = new ArrayList<>(4);
    int mappedCorrect = -1;
    for (int pos = 0; pos < order.size(); pos++) {
      int originalIndex = order.get(pos);
      shuffledOptions.add(question.options().get(originalIndex));
      if (originalIndex == question.correctIndex()) {
        mappedCorrect = pos;
      }
    }
    return new ShuffledQuestion(question, shuffledOptions, mappedCorrect);
  }

  /** Submits an answer choice (`0..3`) for the active question and advances or finishes. */
  public AnswerOutcome submitAnswer(int optionIndex) {
    if (finished) {
      throw new QuizException("Quiz session is already finished");
    }
    if (isOverallExpired()) {
      expireOverallLimit();
      return new AnswerOutcome(
          Math.max(0, currentIndex - 1),
          false,
          true,
          0,
          currentStreak,
          totalScore,
          true);
    }
    if (isQuestionExpired()) {
      return timeoutCurrentQuestion();
    }
    if (optionIndex < 0 || optionIndex > 3) {
      throw new QuizException("Option index out of bounds: " + optionIndex);
    }
    if (eliminatedOptions.contains(optionIndex)) {
      throw new QuizException("Option was eliminated by 50/50 lifeline: " + optionIndex);
    }
    ShuffledQuestion current = currentQuestion();
    int remaining = remainingQuestionSeconds();
    boolean correct = optionIndex == current.correctIndex();
    if (correct) {
      currentStreak++;
      correctCount++;
      if (currentStreak > maxStreak) {
        maxStreak = currentStreak;
      }
    } else {
      currentStreak = 0;
    }
    int earned = ScoreCalculator.scoreForAnswer(correct, remaining, currentStreak);
    totalScore += earned;
    reviewEntries.add(
        new ReviewEntry(
            current.source().id(),
            current.source().category(),
            current.source().difficulty(),
            current.source().prompt(),
            current.options(),
            current.correctIndex(),
            optionIndex,
            false,
            correct,
            earned));
    int answeredIndex = currentIndex;
    advanceQuestion();
    return new AnswerOutcome(
        answeredIndex, correct, false, earned, currentStreak, totalScore, finished);
  }

  /**
   * Checks the injected clock and advances on question timeout or ends on overall time expiry.
   *
   * @return {@code true} if question or session state transitioned due to elapsed time
   */
  public boolean tick() {
    if (finished) {
      return false;
    }
    if (isOverallExpired()) {
      expireOverallLimit();
      return true;
    }
    if (isQuestionExpired()) {
      timeoutCurrentQuestion();
      return true;
    }
    return false;
  }

  /** Explicitly expires the active question as a wrong timeout and advances or finishes. */
  public AnswerOutcome timeoutCurrentQuestion() {
    if (finished) {
      throw new QuizException("Quiz session is already finished");
    }
    ShuffledQuestion current = currentQuestion();
    currentStreak = 0;
    reviewEntries.add(
        new ReviewEntry(
            current.source().id(),
            current.source().category(),
            current.source().difficulty(),
            current.source().prompt(),
            current.options(),
            current.correctIndex(),
            null,
            true,
            false,
            0));
    int timedOutIndex = currentIndex;
    advanceQuestion();
    return new AnswerOutcome(timedOutIndex, false, true, 0, 0, totalScore, finished);
  }

  private void expireOverallLimit() {
    if (finished) {
      return;
    }
    endedByOverallLimit = true;
    currentStreak = 0;
    while (currentIndex < questions.size()) {
      ShuffledQuestion question = questions.get(currentIndex);
      reviewEntries.add(
          new ReviewEntry(
              question.source().id(),
              question.source().category(),
              question.source().difficulty(),
              question.source().prompt(),
              question.options(),
              question.correctIndex(),
              null,
              true,
              false,
              0));
      currentIndex++;
    }
    eliminatedOptions = Set.of();
    finished = true;
  }

  private void advanceQuestion() {
    eliminatedOptions = Set.of();
    currentIndex++;
    if (currentIndex >= questions.size()) {
      finished = true;
      return;
    }
    if (isOverallExpired()) {
      expireOverallLimit();
      return;
    }
    questionStart = clock.instant();
    questionDeadline = questionStart.plusSeconds(perQuestionSeconds);
  }

  /**
   * Activates the single-use 50/50 lifeline on the active question, eliminating exactly two wrong
   * option indices and never the correct option.
   */
  public Set<Integer> useFiftyFifty() {
    if (finished) {
      throw new QuizException("Quiz session is already finished");
    }
    if (fiftyFiftyUsed) {
      throw new QuizException("50/50 lifeline already used in this quiz");
    }
    ShuffledQuestion current = currentQuestion();
    List<Integer> wrongIndices = new ArrayList<>(3);
    for (int index = 0; index < 4; index++) {
      if (index != current.correctIndex()) {
        wrongIndices.add(index);
      }
    }
    shuffleList(wrongIndices, random);
    Set<Integer> removed = new LinkedHashSet<>();
    removed.add(wrongIndices.get(0));
    removed.add(wrongIndices.get(1));
    eliminatedOptions = Set.copyOf(removed);
    fiftyFiftyUsed = true;
    return eliminatedOptions;
  }

  /** Activates the single-use +10 seconds lifeline on the current question. */
  public void useExtraTenSeconds() {
    if (finished) {
      throw new QuizException("Quiz session is already finished");
    }
    if (extraTimeUsed) {
      throw new QuizException("+10s lifeline already used in this quiz");
    }
    questionDeadline = questionDeadline.plusSeconds(10);
    extraTimeUsed = true;
  }

  /** Returns remaining whole seconds (ceil) for the active question. */
  public int remainingQuestionSeconds() {
    if (finished) {
      return 0;
    }
    long millis = Duration.between(clock.instant(), questionDeadline).toMillis();
    if (millis <= 0) {
      return 0;
    }
    return (int) ((millis + 999L) / 1000L);
  }

  /** Returns remaining whole seconds for the overall quiz limit, or {@code null} if unlimited. */
  public Integer remainingOverallSeconds() {
    if (overallDeadline == null) {
      return null;
    }
    if (finished) {
      return 0;
    }
    long millis = Duration.between(clock.instant(), overallDeadline).toMillis();
    if (millis <= 0) {
      return 0;
    }
    return (int) ((millis + 999L) / 1000L);
  }

  /** Returns the current question deadline ceiling used to scale progress bars cleanly. */
  public int currentQuestionBudgetSeconds() {
    return (int) Math.max(1L, Duration.between(questionStart, questionDeadline).toSeconds());
  }

  /** Returns whether the active question deadline has elapsed. */
  public boolean isQuestionExpired() {
    return !finished && !clock.instant().isBefore(questionDeadline);
  }

  /** Returns whether the optional overall quiz time limit has elapsed. */
  public boolean isOverallExpired() {
    return overallDeadline != null && !clock.instant().isBefore(overallDeadline);
  }

  /** Returns the active {@link ShuffledQuestion} until the quiz completes. */
  public ShuffledQuestion currentQuestion() {
    if (finished) {
      throw new QuizException("Quiz session has finished");
    }
    return questions.get(currentIndex);
  }

  /** Returns total number of questions selected for this quiz session. */
  public int questionCount() {
    return questions.size();
  }

  /** Returns the 1-based display number of the active question. */
  public int currentQuestionNumber() {
    return Math.min(currentIndex + 1, questions.size());
  }

  /** Returns configured seconds allotted per question (`10..120`). */
  public int perQuestionSeconds() {
    return perQuestionSeconds;
  }

  /** Returns optional overall quiz limit in seconds, or {@code null} when unlimited. */
  public Integer overallLimitSeconds() {
    return overallLimitSeconds;
  }

  /** Returns category filter configured for this quiz session. */
  public String category() {
    return category;
  }

  /** Returns difficulty filter configured for this quiz session. */
  public String difficulty() {
    return difficulty;
  }

  /** Returns cumulative score earned so far in this session. */
  public int totalScore() {
    return totalScore;
  }

  /** Returns current consecutive correct-answer streak. */
  public int currentStreak() {
    return currentStreak;
  }

  /** Returns highest consecutive correct-answer streak achieved in this session. */
  public int maxStreak() {
    return maxStreak;
  }

  /** Returns total number of correctly answered questions in this session. */
  public int correctCount() {
    return correctCount;
  }

  /** Returns whether the 50/50 lifeline has already been consumed. */
  public boolean isFiftyFiftyUsed() {
    return fiftyFiftyUsed;
  }

  /** Returns whether the +10s lifeline has already been consumed. */
  public boolean isExtraTimeUsed() {
    return extraTimeUsed;
  }

  /** Returns option indices eliminated on the active question by 50/50. */
  public Set<Integer> eliminatedOptions() {
    return eliminatedOptions;
  }

  /** Returns whether all questions finished or overall time expired. */
  public boolean isFinished() {
    return finished;
  }

  /** Returns whether the session ended early due to the overall time limit. */
  public boolean isEndedByOverallLimit() {
    return endedByOverallLimit;
  }

  /** Returns UTC start timestamp captured from the session clock. */
  public Instant startedAt() {
    return sessionStart;
  }

  /** Returns immutable ordered list of shuffled session questions. */
  public List<ShuffledQuestion> questions() {
    return questions;
  }

  /** Returns immutable list of answered or timed-out review entries. */
  public List<ReviewEntry> reviewEntries() {
    return List.copyOf(reviewEntries);
  }
}
