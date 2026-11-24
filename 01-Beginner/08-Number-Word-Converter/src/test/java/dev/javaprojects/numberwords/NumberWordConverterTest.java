package dev.javaprojects.numberwords;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;
import org.junit.jupiter.api.Test;

class NumberWordConverterTest {
  @Test
  void convertsKeyCardinalValuesAndRangeLimits() {
    assertEquals("zero", NumberWordConverter.toWords(0));
    assertEquals("thirteen", NumberWordConverter.toWords(13));
    assertEquals("twenty", NumberWordConverter.toWords(20));
    assertEquals("twenty-one", NumberWordConverter.toWords(21));
    assertEquals("one hundred", NumberWordConverter.toWords(100));
    assertEquals("one hundred one", NumberWordConverter.toWords(101));
    assertEquals("one hundred ten", NumberWordConverter.toWords(110));
    assertEquals("nine hundred ninety-nine", NumberWordConverter.toWords(999));
    assertEquals("one thousand", NumberWordConverter.toWords(1000));
    assertEquals("one thousand one", NumberWordConverter.toWords(1001));
    assertEquals("one million", NumberWordConverter.toWords(1_000_000));

    assertEquals(
        "nine hundred ninety-nine billion nine hundred ninety-nine million "
            + "nine hundred ninety-nine thousand nine hundred ninety-nine",
        NumberWordConverter.toWords(NumberWordConverter.MAX_VALUE));
    assertEquals(
        "minus nine hundred ninety-nine billion nine hundred ninety-nine million "
            + "nine hundred ninety-nine thousand nine hundred ninety-nine",
        NumberWordConverter.toWords(NumberWordConverter.MIN_VALUE));

    assertThrows(
        IllegalArgumentException.class,
        () -> NumberWordConverter.toWords(NumberWordConverter.MAX_VALUE + 1));
    assertThrows(
        IllegalArgumentException.class,
        () -> NumberWordConverter.toWords(NumberWordConverter.MIN_VALUE - 1));
  }

  @Test
  void convertsBritishAndAndOrdinals() {
    assertEquals("one hundred and one", NumberWordConverter.toWords(101, true));
    assertEquals("one thousand and one", NumberWordConverter.toWords(1001, true));
    assertEquals("first", NumberWordConverter.toOrdinal(1));
    assertEquals("twenty-second", NumberWordConverter.toOrdinal(22));
    assertEquals("one hundredth", NumberWordConverter.toOrdinal(100));
    assertEquals("one hundred and fifth", NumberWordConverter.toOrdinal(105, true));
    assertEquals("zeroth", NumberWordConverter.toOrdinal(0));
  }

  @Test
  void parsesOneHundredAndOneWithAndWithoutFlagAndRejectsInvalidPhrases() {
    ParseResult withFlag = NumberWordConverter.fromWords("one hundred and one", true);
    assertTrue(withFlag.success());
    assertEquals(101L, withFlag.value());

    ParseResult withoutFlag = NumberWordConverter.fromWords("one hundred and one", false);
    assertFalse(withoutFlag.success());

    assertEquals(101L, NumberWordConverter.fromWords("ONE HUNDRED-ONE", false).value());
    assertEquals(-42L, NumberWordConverter.fromWords("Negative Forty-Two", false).value());

    assertFalse(NumberWordConverter.fromWords("twenty hundred one", true).success());
    assertFalse(NumberWordConverter.fromWords("foo", true).success());
    assertFalse(NumberWordConverter.fromWords("one thousand million", true).success());
    assertFalse(NumberWordConverter.fromWords("minus zero", true).success());
    assertFalse(NumberWordConverter.fromWords("", true).success());
  }

  @Test
  void seededRoundTripPropertyForTenThousandRandomNumbers() {
    Random random = new Random(2026L);
    long span = NumberWordConverter.MAX_VALUE - NumberWordConverter.MIN_VALUE + 1L;
    for (int i = 0; i < 10_000; i++) {
      long sample = (Math.floorMod(random.nextLong(), span)) + NumberWordConverter.MIN_VALUE;
      boolean useAnd = (i & 1) == 0;
      String words = NumberWordConverter.toWords(sample, useAnd);
      ParseResult parsed = NumberWordConverter.fromWords(words, useAnd);
      assertTrue(parsed.success(), "Failed to parse back: " + words + " (" + parsed.message() + ")");
      assertEquals(sample, parsed.value());
    }
  }
}
