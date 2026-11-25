package dev.javaprojects.palindrome;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PalindromeCheckerTest {
  @Test
  void evaluatesClassicPhrasesNumbersAndEdgeCases() {
    PalindromeResult panama =
        PalindromeChecker.isPalindrome("A man, a plan, a canal: Panama", false);
    assertTrue(panama.palindrome());
    assertEquals("amanaplanacanalpanama", panama.cleaned());

    assertTrue(PalindromeChecker.isPalindrome("Was it a car or a cat I saw?", false).palindrome());
    assertTrue(PalindromeChecker.isPalindrome("12321", false).palindrome());
    assertTrue(PalindromeChecker.isPalindrome("a", false).palindrome());
    assertFalse(PalindromeChecker.isPalindrome("ab", false).palindrome());
    assertTrue(PalindromeChecker.isPalindrome("été", false).palindrome());

    PalindromeResult empty = PalindromeChecker.isPalindrome("", false);
    assertFalse(empty.palindrome());
    assertTrue(empty.message().contains("empty"));

    PalindromeResult punctOnly = PalindromeChecker.isPalindrome("...!!! ---", false);
    assertFalse(punctOnly.palindrome());
    assertEquals("", punctOnly.cleaned());
    assertTrue(punctOnly.message().contains("no alphanumeric"));
  }

  @Test
  void strictVsRelaxedAndEmojiSurrogatePairs() {
    assertFalse(PalindromeChecker.isPalindrome("Racecar", true).palindrome());
    assertTrue(PalindromeChecker.isPalindrome("Racecar", false).palindrome());

    // Surrogate pairs handled by Unicode code points rather than UTF-16 char indices
    assertTrue(PalindromeChecker.isPalindrome("\uD83D\uDE00a\uD83D\uDE00", true).palindrome());
    assertFalse(PalindromeChecker.isPalindrome("\uD83D\uDE00ab", true).palindrome());
    assertTrue(PalindromeChecker.isPalindrome("\uD83D\uDE00radar\uD83D\uDE00", false).palindrome());
  }

  @Test
  void findsLongestPalindromicSubstringAndCountsPalindromicWords() {
    assertEquals("bab", PalindromeChecker.longestPalindromicSubstring("babad"));
    assertEquals("bb", PalindromeChecker.longestPalindromicSubstring("cbbd"));
    assertEquals("", PalindromeChecker.longestPalindromicSubstring(""));
    assertEquals(3, PalindromeChecker.countPalindromicWords("Anna saw Bob racecar today!"));
  }

  @Test
  void batchCheckReadsFileAndSummarizes(@TempDir Path dir) throws IOException {
    Path file = dir.resolve("phrases.txt");
    Files.writeString(
        file, "level\nhello\nNo lemon, no melon\n!!!\n", StandardCharsets.UTF_8);

    BatchSummary summary = PalindromeChecker.batchCheck(file, false);
    assertEquals(4, summary.totalLines());
    assertEquals(2, summary.palindromeCount());
    assertEquals(2, summary.nonPalindromeCount());
  }
}
