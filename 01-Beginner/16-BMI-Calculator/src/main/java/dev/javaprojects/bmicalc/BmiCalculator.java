package dev.javaprojects.bmicalc;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;
import java.util.Objects;

/**
 * Pure Body Mass Index calculator supporting metric (kg, cm) and imperial (lb, ft+in) inputs,
 * WHO categories, healthy weight ranges, and adult age-note logic.
 */
public final class BmiCalculator {
  /** Minimum valid weight in kilograms. */
  public static final double MIN_WEIGHT_KG = 20.0;

  /** Maximum valid weight in kilograms. */
  public static final double MAX_WEIGHT_KG = 500.0;

  /** Minimum valid height in centimeters. */
  public static final double MIN_HEIGHT_CM = 100.0;

  /** Maximum valid height in centimeters. */
  public static final double MAX_HEIGHT_CM = 250.0;

  /** Required disclaimer text. */
  public static final String DISCLAIMER = "BMI is a screening tool, not medical advice.";

  private static final double KG_PER_LB = 0.45359237;
  private static final double CM_PER_INCH = 2.54;

  private BmiCalculator() {}

  /** Evaluates BMI from metric inputs ({@code weightKg}, {@code heightCm}) and {@code ageYears}. */
  public static BmiResult calculateMetric(double weightKg, double heightCm, int ageYears) {
    validateMetrics(weightKg, heightCm, ageYears);
    double heightMeters = heightCm / 100.0;
    double rawBmi = weightKg / (heightMeters * heightMeters);
    double roundedBmi = roundOneDecimal(rawBmi);
    String category = categoryFor(roundedBmi);
    double healthyMinKg = roundOneDecimal(18.5 * heightMeters * heightMeters);
    double healthyMaxKg = roundOneDecimal(24.9 * heightMeters * heightMeters);
    boolean adult = ageYears >= 18;
    String ageNote =
        adult
            ? ""
            : "Note: Individuals under 18 should not use WHO adult BMI categories.";
    return new BmiResult(
        roundOneDecimal(weightKg),
        roundOneDecimal(heightCm),
        ageYears,
        roundedBmi,
        category,
        healthyMinKg,
        healthyMaxKg,
        adult,
        ageNote);
  }

  /** Evaluates BMI from imperial inputs ({@code pounds}, {@code feet}, {@code inches}). */
  public static BmiResult calculateImperial(
      double pounds, int feet, double inches, int ageYears) {
    if (!Double.isFinite(pounds) || !Double.isFinite(inches) || feet < 0 || inches < 0.0) {
      throw new BmiValidationException("Imperial measurements must be non-negative finite values");
    }
    double weightKg = pounds * KG_PER_LB;
    double heightCm = ((feet * 12.0) + inches) * CM_PER_INCH;
    return calculateMetric(weightKg, heightCm, ageYears);
  }

  /** Maps a 1-decimal rounded BMI value to its WHO classification. */
  public static String categoryFor(double bmi) {
    if (!Double.isFinite(bmi) || bmi <= 0.0) {
      throw new BmiValidationException("BMI must be positive");
    }
    if (bmi < 16.0) {
      return "Severe thinness";
    }
    if (bmi < 17.0) {
      return "Moderate thinness";
    }
    if (bmi < 18.5) {
      return "Mild thinness";
    }
    if (bmi < 25.0) {
      return "Normal";
    }
    if (bmi < 30.0) {
      return "Overweight";
    }
    if (bmi < 35.0) {
      return "Obese class I";
    }
    if (bmi < 40.0) {
      return "Obese class II";
    }
    return "Obese class III";
  }

  /** Rounds a finite value to 1 decimal place using {@link RoundingMode#HALF_UP}. */
  public static double roundOneDecimal(double value) {
    return BigDecimal.valueOf(value).setScale(1, RoundingMode.HALF_UP).doubleValue();
  }

  private static void validateMetrics(double weightKg, double heightCm, int ageYears) {
    if (!Double.isFinite(weightKg)
        || weightKg < MIN_WEIGHT_KG
        || weightKg > MAX_WEIGHT_KG) {
      throw new BmiValidationException(
          "Weight must be between " + MIN_WEIGHT_KG + " and " + MAX_WEIGHT_KG + " kg");
    }
    if (!Double.isFinite(heightCm)
        || heightCm < MIN_HEIGHT_CM
        || heightCm > MAX_HEIGHT_CM) {
      throw new BmiValidationException(
          "Height must be between " + MIN_HEIGHT_CM + " and " + MAX_HEIGHT_CM + " cm");
    }
    if (ageYears < 1 || ageYears > 120) {
      throw new BmiValidationException("Age must be between 1 and 120 years");
    }
  }

  /** Complete BMI calculation output including healthy weight bounds and age notice. */
  public record BmiResult(
      double weightKg,
      double heightCm,
      int ageYears,
      double bmi,
      String category,
      double healthyMinKg,
      double healthyMaxKg,
      boolean adult,
      String ageNote) {
    /** Validates non-null text fields. */
    public BmiResult {
      Objects.requireNonNull(category, "category must not be null");
      Objects.requireNonNull(ageNote, "ageNote must not be null");
    }

    /** Formats a detailed multi-line BMI summary including the required screening disclaimer. */
    public String formatReport() {
      StringBuilder sb = new StringBuilder();
      sb.append(String.format(Locale.ROOT, "Weight   : %.1f kg%n", weightKg));
      sb.append(String.format(Locale.ROOT, "Height   : %.1f cm%n", heightCm));
      sb.append(String.format(Locale.ROOT, "Age      : %d%n", ageYears));
      sb.append(String.format(Locale.ROOT, "BMI      : %.1f%n", bmi));
      if (adult) {
        sb.append("Category : ").append(category).append('\n');
      } else {
        sb.append("Category : N/A (adult category reference: ").append(category).append(")\n");
        sb.append(ageNote).append('\n');
      }
      sb.append(
          String.format(
              Locale.ROOT, "Healthy weight range for height: %.1f - %.1f kg%n",
              healthyMinKg, healthyMaxKg));
      sb.append("Notice   : ").append(DISCLAIMER).append('\n');
      return sb.toString();
    }
  }
}
