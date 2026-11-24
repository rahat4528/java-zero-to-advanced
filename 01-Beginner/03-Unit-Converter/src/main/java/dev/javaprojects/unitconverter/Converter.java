package dev.javaprojects.unitconverter;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Multi-category unit converter using table-driven rational factors and dedicated thermodynamic
 * temperature conversions.
 */
public final class Converter {
  private static final MathContext CALC_MC = MathContext.DECIMAL128;
  private static final MathContext DISPLAY_MC = new MathContext(6, RoundingMode.HALF_UP);
  private static final BigDecimal KELVIN_OFFSET = new BigDecimal("273.15");
  private static final BigDecimal NINE = new BigDecimal("9");
  private static final BigDecimal FIVE = new BigDecimal("5");
  private static final BigDecimal THIRTY_TWO = new BigDecimal("32");

  private final Map<UnitCategory, List<UnitDefinition>> unitsByCategory =
      new EnumMap<>(UnitCategory.class);
  private final Map<UnitCategory, Map<String, UnitDefinition>> aliasLookup =
      new EnumMap<>(UnitCategory.class);
  private final Map<String, String> temperatureAliases = new HashMap<>();

  /** Initializes all category unit tables and case-insensitive aliases. */
  public Converter() {
    for (UnitCategory category : UnitCategory.values()) {
      unitsByCategory.put(category, new ArrayList<>());
      aliasLookup.put(category, new HashMap<>());
    }
    registerLengthUnits();
    registerMassUnits();
    registerVolumeUnits();
    registerSpeedUnits();
    registerDataSizeUnits();
    registerTemperatureAliases();
  }

  /** Returns the canonical unit codes available in a category. */
  public List<String> canonicalUnits(UnitCategory category) {
    Objects.requireNonNull(category, "category must not be null");
    if (category == UnitCategory.TEMPERATURE) {
      return List.of("C", "F", "K");
    }
    List<String> codes = new ArrayList<>();
    for (UnitDefinition def : unitsByCategory.get(category)) {
      codes.add(def.canonicalCode());
    }
    return List.copyOf(codes);
  }

  /**
   * Converts {@code value} between two units in {@code category}, returning a high-precision
   * result.
   */
  public BigDecimal convertValue(
      UnitCategory category, String fromAlias, String toAlias, BigDecimal value) {
    Objects.requireNonNull(category, "category must not be null");
    Objects.requireNonNull(fromAlias, "fromAlias must not be null");
    Objects.requireNonNull(toAlias, "toAlias must not be null");
    Objects.requireNonNull(value, "value must not be null");

    if (category == UnitCategory.TEMPERATURE) {
      String from = resolveTempCode(fromAlias);
      String to = resolveTempCode(toAlias);
      return convertTemperature(from, to, value);
    }

    UnitDefinition from = resolveLinearUnit(category, fromAlias);
    UnitDefinition to = resolveLinearUnit(category, toAlias);
    if (from.canonicalCode().equals(to.canonicalCode())) {
      return value;
    }
    BigDecimal baseValue =
        value.multiply(from.factorNumerator(), CALC_MC).divide(from.factorDenominator(), CALC_MC);
    return baseValue
        .multiply(to.factorDenominator(), CALC_MC)
        .divide(to.factorNumerator(), CALC_MC);
  }

  /** Converts and formats a value with 6 significant digits using {@link MathContext}. */
  public ConversionRecord convert(
      UnitCategory category, String fromAlias, String toAlias, BigDecimal value) {
    String fromCode =
        category == UnitCategory.TEMPERATURE
            ? resolveTempCode(fromAlias)
            : resolveLinearUnit(category, fromAlias).canonicalCode();
    String toCode =
        category == UnitCategory.TEMPERATURE
            ? resolveTempCode(toAlias)
            : resolveLinearUnit(category, toAlias).canonicalCode();

    BigDecimal raw = convertValue(category, fromAlias, toAlias, value);
    String formatted = formatSixSignificantDigits(raw);
    return new ConversionRecord(category, fromCode, toCode, value, raw, formatted);
  }

  /** Formats a {@link BigDecimal} to 6 significant digits without trailing decimal noise. */
  public static String formatSixSignificantDigits(BigDecimal value) {
    Objects.requireNonNull(value, "value must not be null");
    if (value.compareTo(BigDecimal.ZERO) == 0) {
      return "0";
    }
    BigDecimal rounded = value.round(DISPLAY_MC);
    BigDecimal stripped = rounded.stripTrailingZeros();
    if (stripped.scale() < 0 && stripped.abs().compareTo(new BigDecimal("1000000")) < 0) {
      return stripped.setScale(0, RoundingMode.UNNECESSARY).toPlainString();
    }
    return stripped.toPlainString();
  }

  /** Converts temperature values after validating against absolute zero. */
  public static BigDecimal convertTemperature(String fromCode, String toCode, BigDecimal value) {
    Objects.requireNonNull(fromCode, "fromCode must not be null");
    Objects.requireNonNull(toCode, "toCode must not be null");
    Objects.requireNonNull(value, "value must not be null");

    BigDecimal kelvin = toKelvin(fromCode, value);
    if (kelvin.compareTo(BigDecimal.ZERO) < 0) {
      throw new UnitConversionException(
          "Temperature cannot be below absolute zero (0 K / -273.15 C / -459.67 F)");
    }
    if (fromCode.equals(toCode)) {
      return value;
    }
    return fromKelvin(toCode, kelvin);
  }

  private static BigDecimal toKelvin(String code, BigDecimal value) {
    return switch (code) {
      case "K" -> value;
      case "C" -> value.add(KELVIN_OFFSET, CALC_MC);
      case "F" ->
          value
              .subtract(THIRTY_TWO, CALC_MC)
              .multiply(FIVE, CALC_MC)
              .divide(NINE, CALC_MC)
              .add(KELVIN_OFFSET, CALC_MC);
      default -> throw new UnitConversionException("Unknown temperature unit: " + code);
    };
  }

  private static BigDecimal fromKelvin(String code, BigDecimal kelvin) {
    return switch (code) {
      case "K" -> kelvin;
      case "C" -> kelvin.subtract(KELVIN_OFFSET, CALC_MC);
      case "F" ->
          kelvin
              .subtract(KELVIN_OFFSET, CALC_MC)
              .multiply(NINE, CALC_MC)
              .divide(FIVE, CALC_MC)
              .add(THIRTY_TWO, CALC_MC);
      default -> throw new UnitConversionException("Unknown temperature unit: " + code);
    };
  }

  private UnitDefinition resolveLinearUnit(UnitCategory category, String alias) {
    String key = normalize(alias);
    UnitDefinition found = aliasLookup.get(category).get(key);
    if (found == null) {
      throw new UnitConversionException(
          "Unknown " + category.displayName() + " unit: '" + alias + "'");
    }
    return found;
  }

  private String resolveTempCode(String alias) {
    String code = temperatureAliases.get(normalize(alias));
    if (code == null) {
      throw new UnitConversionException("Unknown Temperature unit: '" + alias + "'");
    }
    return code;
  }

  private static String normalize(String alias) {
    return alias.trim().toLowerCase(Locale.ROOT);
  }

  private void register(
      UnitCategory category,
      String code,
      String name,
      String num,
      String den,
      String... aliases) {
    List<String> aliasList = new ArrayList<>();
    aliasList.add(code);
    aliasList.add(name);
    for (String alias : aliases) {
      aliasList.add(alias);
    }
    UnitDefinition def =
        new UnitDefinition(
            category, code, name, new BigDecimal(num), new BigDecimal(den), aliasList);
    unitsByCategory.get(category).add(def);
    Map<String, UnitDefinition> lookup = aliasLookup.get(category);
    for (String alias : aliasList) {
      lookup.put(normalize(alias), def);
    }
  }

  private void registerLengthUnits() {
    register(UnitCategory.LENGTH, "mm", "millimeter", "0.001", "1", "millimeters", "millimetre");
    register(UnitCategory.LENGTH, "cm", "centimeter", "0.01", "1", "centimeters", "centimetre");
    register(UnitCategory.LENGTH, "m", "meter", "1", "1", "meters", "metre", "metres");
    register(UnitCategory.LENGTH, "km", "kilometer", "1000", "1", "kilometers", "kilometre");
    register(UnitCategory.LENGTH, "in", "inch", "0.0254", "1", "inches");
    register(UnitCategory.LENGTH, "ft", "foot", "0.3048", "1", "feet");
    register(UnitCategory.LENGTH, "yd", "yard", "0.9144", "1", "yards");
    register(UnitCategory.LENGTH, "mi", "mile", "1609.344", "1", "miles");
  }

  private void registerMassUnits() {
    register(UnitCategory.MASS, "mg", "milligram", "0.001", "1", "milligrams");
    register(UnitCategory.MASS, "g", "gram", "1", "1", "grams");
    register(UnitCategory.MASS, "kg", "kilogram", "1000", "1", "kilograms");
    register(UnitCategory.MASS, "oz", "ounce", "28.349523125", "1", "ounces");
    register(UnitCategory.MASS, "lb", "pound", "453.59237", "1", "pounds", "lbs");
  }

  private void registerVolumeUnits() {
    register(UnitCategory.VOLUME, "ml", "milliliter", "0.001", "1", "milliliters", "millilitre");
    register(UnitCategory.VOLUME, "l", "liter", "1", "1", "liters", "litre", "litres");
    register(UnitCategory.VOLUME, "tsp", "teaspoon", "0.00492892159375", "1", "teaspoons");
    register(UnitCategory.VOLUME, "tbsp", "tablespoon", "0.01478676478125", "1", "tablespoons");
    register(UnitCategory.VOLUME, "cup", "cup", "0.2365882365", "1", "cups", "us cup");
    register(
        UnitCategory.VOLUME, "US gal", "us gallon", "3.785411784", "1", "gal", "gallon",
        "gallons");
  }

  private void registerSpeedUnits() {
    register(UnitCategory.SPEED, "m/s", "meters per second", "1", "1", "mps", "m/sec");
    register(UnitCategory.SPEED, "km/h", "kilometers per hour", "1000", "3600", "kph", "kmh");
    register(UnitCategory.SPEED, "mph", "miles per hour", "1609.344", "3600", "mi/h");
    register(UnitCategory.SPEED, "knot", "knots", "1852", "3600", "kt", "kts");
  }

  private void registerDataSizeUnits() {
    register(UnitCategory.DATA_SIZE, "B", "byte", "1", "1", "bytes");
    register(UnitCategory.DATA_SIZE, "KB", "kilobyte", "1024", "1", "kilobytes", "kib");
    register(UnitCategory.DATA_SIZE, "MB", "megabyte", "1048576", "1", "megabytes", "mib");
    register(UnitCategory.DATA_SIZE, "GB", "gigabyte", "1073741824", "1", "gigabytes", "gib");
    register(
        UnitCategory.DATA_SIZE, "TB", "terabyte", "1099511627776", "1", "terabytes", "tib");
  }

  private void registerTemperatureAliases() {
    for (String alias : List.of("c", "°c", "celsius", "centigrade")) {
      temperatureAliases.put(alias, "C");
    }
    for (String alias : List.of("f", "°f", "fahrenheit")) {
      temperatureAliases.put(alias, "F");
    }
    for (String alias : List.of("k", "kelvin")) {
      temperatureAliases.put(alias, "K");
    }
  }
}
