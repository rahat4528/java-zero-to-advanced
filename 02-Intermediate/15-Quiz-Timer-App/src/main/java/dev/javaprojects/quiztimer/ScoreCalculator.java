package dev.javaprojects.quiztimer;

/**
 * Pure timed quiz scoring calculator awarding {@code 10} base points plus remaining seconds and
 * streak bonuses ({@code +2} per step starting from streak {@code 3}).
 */
public final class ScoreCalculator {
  /** Base points awarded for every correct answer regardless of speed. */
  public static final int BASE_POINTS = 10;

  private ScoreCalculator() {}

  /** Computes score earned for one answered question (`0` when incorrect or timed out). */
  public static int scoreForAnswer(boolean correct, int remainingSeconds, int newStreak) {
    if (!correct) {
      return 0;
    }
    int timeBonus = Math.max(0, remainingSeconds);
    int streakBonus = newStreak >= 3 ? (newStreak - 2) * 2 : 0;
    return BASE_POINTS + timeBonus + streakBonus;
  }
}
