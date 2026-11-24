package dev.javaprojects.unitconverter;

/** Supported measurement categories for unit conversions. */
public enum UnitCategory {
  LENGTH("Length"),
  MASS("Mass"),
  TEMPERATURE("Temperature"),
  VOLUME("Volume"),
  SPEED("Speed"),
  DATA_SIZE("Data Size");

  private final String displayName;

  UnitCategory(String displayName) {
    this.displayName = displayName;
  }

  /** Returns the human-readable category title. */
  public String displayName() {
    return displayName;
  }
}
