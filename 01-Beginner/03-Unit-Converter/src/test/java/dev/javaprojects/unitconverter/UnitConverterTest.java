package dev.javaprojects.unitconverter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class UnitConverterTest {
  private final Converter converter = new Converter();

  @Test
  void convertsKnownPhysicalIdentities() {
    ConversionRecord mileToMeters =
        converter.convert(UnitCategory.LENGTH, "mi", "meters", BigDecimal.ONE);
    assertEquals("1609.34", mileToMeters.formattedResult());
    assertEquals(
        0,
        new BigDecimal("1609.344")
            .compareTo(converter.convertValue(UnitCategory.LENGTH, "mi", "m", BigDecimal.ONE)));

    ConversionRecord kbToBytes =
        converter.convert(UnitCategory.DATA_SIZE, "KB", "B", BigDecimal.ONE);
    assertEquals("1024", kbToBytes.formattedResult());
  }

  @Test
  void convertsTemperaturesAndRejectsBelowAbsoluteZero() {
    assertEquals(
        0,
        new BigDecimal("32")
            .compareTo(
                converter.convertValue(UnitCategory.TEMPERATURE, "C", "F", BigDecimal.ZERO)));
    assertEquals(
        0,
        new BigDecimal("273.15")
            .compareTo(
                converter.convertValue(UnitCategory.TEMPERATURE, "celsius", "k", BigDecimal.ZERO)));
    assertEquals(
        0,
        new BigDecimal("100")
            .compareTo(
                converter.convertValue(
                    UnitCategory.TEMPERATURE, "F", "C", new BigDecimal("212"))));

    assertThrows(
        UnitConversionException.class,
        () ->
            converter.convert(
                UnitCategory.TEMPERATURE, "C", "K", new BigDecimal("-300")));
    assertThrows(
        UnitConversionException.class,
        () ->
            converter.convert(
                UnitCategory.TEMPERATURE, "F", "C", new BigDecimal("-500")));
    assertThrows(
        UnitConversionException.class,
        () ->
            converter.convert(
                UnitCategory.TEMPERATURE, "K", "C", new BigDecimal("-0.01")));
  }

  @Test
  void roundTripRelativeErrorBelowToleranceForEveryUnitPair() {
    BigDecimal sample = new BigDecimal("123.456");
    BigDecimal tolerance = new BigDecimal("1e-9");
    for (UnitCategory category : UnitCategory.values()) {
      List<String> units = converter.canonicalUnits(category);
      for (String from : units) {
        for (String to : units) {
          BigDecimal forward = converter.convertValue(category, from, to, sample);
          BigDecimal back = converter.convertValue(category, to, from, forward);
          BigDecimal relErr =
              back.subtract(sample).abs().divide(sample.abs(), java.math.MathContext.DECIMAL128);
          assertTrue(
              relErr.compareTo(tolerance) < 0,
              "Round-trip failed for " + category + " " + from + "->" + to + " err=" + relErr);
        }
      }
    }
  }

  @Test
  void supportsCaseInsensitiveAliasesAndSameUnitIdentity() {
    ConversionRecord r1 =
        converter.convert(UnitCategory.LENGTH, "METER", "Meters", new BigDecimal("42.5"));
    assertEquals("m", r1.fromCode());
    assertEquals("m", r1.toCode());
    assertEquals("42.5", r1.formattedResult());

    ConversionRecord r2 =
        converter.convert(UnitCategory.VOLUME, "gallons", "tsp", BigDecimal.ONE);
    assertEquals("US gal", r2.fromCode());
    assertEquals("768", r2.formattedResult());
  }

  @Test
  void rejectsUnknownUnitOrCategoryMismatch() {
    assertThrows(
        UnitConversionException.class,
        () -> converter.convert(UnitCategory.LENGTH, "lightyear", "m", BigDecimal.ONE));
    assertThrows(
        UnitConversionException.class,
        () -> converter.convert(UnitCategory.MASS, "m", "kg", BigDecimal.ONE));
    assertThrows(
        UnitConversionException.class,
        () -> converter.convert(UnitCategory.TEMPERATURE, "rankine", "C", BigDecimal.ONE));
  }

  @Test
  void historyBoundsToTenMostRecentEntries() {
    History history = new History();
    for (int i = 1; i <= 15; i++) {
      ConversionRecord rec =
          converter.convert(UnitCategory.DATA_SIZE, "KB", "B", BigDecimal.valueOf(i));
      history.record(rec);
    }
    assertEquals(10, history.size());
    assertEquals(BigDecimal.valueOf(15), history.entries().get(0).inputValue());
    assertEquals(BigDecimal.valueOf(6), history.entries().get(9).inputValue());
  }
}
