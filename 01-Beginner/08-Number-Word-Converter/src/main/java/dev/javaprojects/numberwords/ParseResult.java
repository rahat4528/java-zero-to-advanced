package dev.javaprojects.numberwords;

/**
 * Result of parsing an English number phrase into a {@code long}.
 *
 * @param success whether parsing succeeded
 * @param value parsed integer value when {@code success} is true (0 otherwise)
 * @param message status or diagnostic error message
 */
public record ParseResult(boolean success, long value, String message) {}
