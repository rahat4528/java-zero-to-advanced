package dev.javaprojects.madlibs;

/** Sealed AST token produced by parsing a Mad Libs template. */
public sealed interface Token permits Token.TextToken, Token.PlaceholderToken {
  /** Literal text segment. */
  record TextToken(String text) implements Token {}

  /**
   * Placeholder token. Indexed placeholders (such as {@code noun#1}) share {@code slotKey} across
   * occurrences, whereas unindexed placeholders receive distinct slot keys.
   */
  record PlaceholderToken(String slotKey, String rawName, String type, boolean indexed)
      implements Token {}
}
