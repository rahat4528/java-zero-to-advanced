package dev.javaprojects.bmicalc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BmiCalculatorTest {
  @Test
  void computesStandardMetricAndRoundingToOneDecimal() {
    BmiCalculator.BmiResult result = BmiCalculator.calculateMetric(70.0, 175.0, 28);
    assertEquals(22.9, result.bmi(), 1e-9);
    assertEquals("Normal", result.category());
    assertEquals(56.7, result.healthyMinKg(), 1e-9);
    assertEquals(76.3, result.healthyMaxKg(), 1e-9);
    assertTrue(result.formatReport().contains("screening tool, not medical advice"));
  }

  @Test
  void checksExactWhoBoundaries() {
    assertEquals("Severe thinness", BmiCalculator.categoryFor(15.9));
    assertEquals("Moderate thinness", BmiCalculator.categoryFor(16.0));
    assertEquals("Mild thinness", BmiCalculator.categoryFor(18.4));
    assertEquals("Normal", BmiCalculator.categoryFor(18.5));
    assertEquals("Normal", BmiCalculator.categoryFor(24.9));
    assertEquals("Overweight", BmiCalculator.categoryFor(25.0));
    assertEquals("Overweight", BmiCalculator.categoryFor(29.9));
    assertEquals("Obese class I", BmiCalculator.categoryFor(30.0));
    assertEquals("Obese class II", BmiCalculator.categoryFor(35.0));
    assertEquals("Obese class III", BmiCalculator.categoryFor(40.0));
  }

  @Test
  void convertsImperialUnitsAndFlagsUnderEighteen() {
    // 154.3236 lb ~= 70 kg, 5 ft 9 in = 175.26 cm -> 22.8 Normal
    BmiCalculator.BmiResult imp = BmiCalculator.calculateImperial(154.3236, 5, 9.0, 30);
    assertEquals(22.8, imp.bmi(), 1e-9);
    assertEquals("Normal", imp.category());

    BmiCalculator.BmiResult teen = BmiCalculator.calculateMetric(55.0, 165.0, 15);
    assertFalse(teen.adult());
    assertTrue(teen.ageNote().contains("under 18"));
  }

  @Test
  void rejectsOutOfRangeInputsAndPersistsCsvHistory(@TempDir Path dir) throws IOException {
    assertThrows(BmiValidationException.class, () -> BmiCalculator.calculateMetric(19.9, 170, 25));
    assertThrows(BmiValidationException.class, () -> BmiCalculator.calculateMetric(500.1, 170, 25));
    assertThrows(BmiValidationException.class, () -> BmiCalculator.calculateMetric(70, 99.9, 25));
    assertThrows(BmiValidationException.class, () -> BmiCalculator.calculateMetric(70, 250.1, 25));
    assertThrows(BmiValidationException.class, () -> BmiCalculator.calculateMetric(70, 170, 0));

    Clock fixed = Clock.fixed(Instant.parse("2026-06-01T12:00:00Z"), ZoneOffset.UTC);
    BmiHistoryStore store = new BmiHistoryStore(dir.resolve("bmi.csv"), fixed);
    store.append(BmiCalculator.calculateMetric(70, 175, 25));
    assertEquals(2, store.readLines().size());
    assertTrue(store.readLines().get(1).contains("22.9,Normal"));
  }
}
