package dev.javaprojects.unitconverter;

/** Exception thrown for unknown categories, unknown unit aliases, or invalid magnitudes. */
public class UnitConversionException extends IllegalArgumentException {
  private static final long serialVersionUID = 1L;

  /** Creates a conversion exception with a clear error message. */
  public UnitConversionException(String message) {
    super(message);
  }
}
