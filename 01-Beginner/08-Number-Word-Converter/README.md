# 08-Number-Word-Converter

A Java 21 bidirectional converter translating 64-bit integers in `[-999,999,999,999, +999,999,999,999]` to English cardinal/ordinal words and parsing English number phrases back to integers.

---

## 1. Overview
**08-Number-Word-Converter** converts integers into English words with hyphenated 21–99 compounds, `"minus"` prefixes, optional British `--and` phrasing (`"one hundred and one"`), and ordinal forms (`"first"`, `"twenty-second"`). Its grammar-driven parser converts case-, space-, and hyphen-tolerant phrases back to `long` and rejects invalid English constructs (`"twenty hundred one"`, `"one thousand million"`).

---

## 2. Problem Statement
Ad-hoc string splitters either misformat scale boundaries (`1000`, `1,000,000`), break on British `"and"` insertion, or blindly sum tokens in word-to-number parsing so invalid phrases like `"twenty hundred one"` silently parse to garbage numbers.

---

## 3. Objectives
- Support cardinal conversion across `[-999,999,999,999, 999,999,999,999]` (`MIN_VALUE` to `MAX_VALUE`).
- Support optional `--and` British style (`"one hundred and one"`, `"one thousand and one"`) and `--ordinal` forms.
- Parse words to integers tolerating mixed case, spaces, and hyphens, accepting `"minus"` or `"negative"`, and enforcing `--and` rules.
- Provide `--batch` mode reading one input per line from standard input.

---

## 4. Features
- **Lookup Tables + Strict Parser State Machine**: Rejects invalid constructs (`"twenty hundred one"`, `"foo"`, `"minus zero"`, out-of-order scales).
- **Ordinals**: Handles irregular stems (`first`, `second`, `third`, `fifth`, `eighth`, `ninth`, `twelfth`, `-tieth`) and hyphenated compounds (`twenty-second`).
- **10,000-Sample Seeded Round-Trip Verification**: Guarantees every generated phrase parses back identically.

---

## 5. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — `ParseResult` record and switch expressions.
- **Core APIs**: `java.util.Map`, `java.util.Random`, `java.util.Scanner` — standard JDK only.
- **Testing & Quality**: JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google-style Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Database Required**: No.
- **Internet / External Service Required**: No.

---

## 6. Folder Structure
```text
08-Number-Word-Converter/
├── config/checkstyle.xml
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/java/dev/javaprojects/numberwords/
    │   ├── Main.java
    │   ├── NumberWordConverter.java
    │   └── ParseResult.java
    └── test/java/dev/javaprojects/numberwords/
        └── NumberWordConverterTest.java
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
java -jar target\number-word-converter-1.0.0.jar
java -jar target\number-word-converter-1.0.0.jar --and --batch
java -jar target\number-word-converter-1.0.0.jar --ordinal --batch
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/number-word-converter-1.0.0.jar
```

---

## 9. Testing Instructions
```bash
./mvnw -B -ntp clean verify
```
JaCoCo coverage across non-`Main` logic classes: `211/224` lines (`94.2%`).

---

## 10. Demo Evidence
Captured from running `--and --batch` and `--ordinal --batch` modes:

```text
> java -jar target\number-word-converter-1.0.0.jar --and --batch
Input: 101 / "one hundred and one" / "twenty hundred one" / -42
one hundred and one
101
Error: Invalid use of 'hundred'
minus forty-two

> java -jar target\number-word-converter-1.0.0.jar --ordinal --batch
Input: 1 / 22
first
twenty-second
```

---

## 11. Known Limitations
- Supported values span `-999,999,999,999` through `999,999,999,999` (short-scale billion); numbers outside this range throw an explicit error.
- Word-to-number parsing converts cardinal phrases rather than ordinal words (`"twenty-second"` -> integer is outside the parser scope).

---

## 12. Testing Status
- **Built**: Yes (`maven.compiler.release=21` compiled with `JBR-25.0.2`, `-Xlint:all -Werror`, zero warnings; Checkstyle + SpotBugs `-Pquality` passed with 0 findings).
- **Run**: Yes (batch `--and`, `--ordinal`, and invalid-phrase error demos verified).
- **Tested**: 4 / 4 JUnit 5 tests passed (including 10,000-iteration seeded round-trip test; 0 failed, 0 skipped).
- **Unverified**: None.
