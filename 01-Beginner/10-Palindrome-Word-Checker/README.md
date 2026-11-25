# 10-Palindrome-Word-Checker

A Java 21 Unicode code-point aware console palindrome analyzer supporting relaxed and strict modes, longest palindromic substring search, palindromic word counting, and file batch checking.

---

## 1. Overview
**10-Palindrome-Word-Checker** evaluates words, phrases, numbers, emoji strings, and batch text files for palindromic symmetry using Unicode code points (`Character.isLetterOrDigit(int)` and `Character.toLowerCase(int)`). It displays the cleaned string used during relaxed inspection, finds the longest palindromic substring via expand-around-center, and counts palindromic words in free-form text.

---

## 2. Problem Statement
UTF-16 `char`-indexed palindrome checks split supplementary Unicode characters (such as emojis represented as surrogate pairs) and fail on phrases containing punctuation, whitespace, or mixed casing without reporting the cleaned sequence actually tested.

---

## 3. Objectives
- Perform code-point level two-pointer comparisons rather than UTF-16 `char` indexing.
- Support **relaxed** mode (strip non-alphanumerics, lowercase code points) and **strict** mode (exact code-point comparison).
- Define explicit non-palindrome behavior + clear messages for empty and punctuation-only inputs.
- Find the longest palindromic substring (`expand-around-center`, deterministic first-found tie-breaking).
- Count palindromic words and batch-check UTF-8 files with pass/fail summaries.

---

## 4. Features
- **Code-Point Two-Pointer Check**: Safely handles accented letters (`"été"`) and supplementary emoji surrogate pairs.
- **Relaxed vs. Strict Inspection**: Prints the exact `cleaned` string evaluated alongside the diagnostic reason.
- **Longest Palindromic Substring**: Deterministic expand-around-center (`"babad" -> "bab"`).
- **Batch CLI Mode**: `--batch <file> [--strict]` reports per-line outcomes and total counts.

---

## 5. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — records (`PalindromeResult`, `BatchSummary`) and switch expressions.
- **Core APIs**: `java.lang.String#codePoints()`, `java.lang.Character`, `java.nio.file.Files`, `java.util.Scanner` — standard JDK only.
- **Testing & Quality**: JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google-style Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Database Required**: No.
- **Internet / External Service Required**: No.

---

## 6. Folder Structure
```text
10-Palindrome-Word-Checker/
├── config/checkstyle.xml
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/java/dev/javaprojects/palindrome/
    │   ├── BatchSummary.java
    │   ├── Main.java
    │   ├── PalindromeChecker.java
    │   └── PalindromeResult.java
    └── test/java/dev/javaprojects/palindrome/
        └── PalindromeCheckerTest.java
```

---

## 7. Prerequisites
- **JDK 21+** (`java` and `javac`)
- No database or external network required

---

## 8. Build and Run

### Windows (PowerShell / CMD)
```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp clean verify -Pquality
java -jar target\palindrome-word-checker-1.0.0.jar
java -jar target\palindrome-word-checker-1.0.0.jar --batch phrases.txt
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/palindrome-word-checker-1.0.0.jar
```

---

## 9. Testing Instructions
```bash
./mvnw -B -ntp clean verify
```
JaCoCo coverage across non-`Main` logic classes: `81/82` lines (`98.8%`).

---

## 10. Demo Evidence
Captured from `--batch` execution and interactive menu options (`3` longest substring `"babad"`, `4` word count `"Anna saw Bob racecar today"`):

```text
Line 1 [PASS] "A man, a plan, a canal: Panama" -> cleaned="amanaplanacanalpanama" (Palindrome confirmed.)
Line 2 [PASS] "Was it a car or a cat I saw?" -> cleaned="wasitacaroracatisaw" (Palindrome confirmed.)
Line 3 [FAIL] "babad" -> cleaned="babad" (Not a palindrome (mismatch at code point index 0).)
Line 4 [FAIL] "!!!" -> cleaned="" (Not a palindrome: input contains no alphanumeric characters.)
Summary: total=4, palindromes=2, non-palindromes=2
```

```text
Choose option: Enter text: Longest palindromic substring: "bab"
Choose option: Enter text: Palindromic words count: 3
Choose option: Goodbye.
```

---

## 11. Known Limitations
- Unicode normalization (such as NFC vs. NFD decomposed combining diacritics like `e` + `U+0301`) is not applied automatically; precomposed forms (`"été"`) compare symmetrically, whereas combining marks are filtered out by `Character.isLetterOrDigit` as separate code points.

---

## 12. Testing Status
- **Built**: Yes (`maven.compiler.release=21` compiled with `JBR-25.0.2`, `-Xlint:all -Werror`, zero warnings; Checkstyle + SpotBugs `-Pquality` passed with 0 findings).
- **Run**: Yes (batch file run and interactive submenu execution verified).
- **Tested**: 4 / 4 JUnit 5 tests passed (0 failed, 0 skipped).
- **Unverified**: None.
