# 14-PDF-Generator-App

A Java 21 Markdown-lite to PDF CLI generator built on Apache PDFBox 3, featuring an AST parser (`#`/`##`/`###` headings, paragraphs, bullet & numbered lists, rules, pipe tables, images, `\pagebreak`), font-metric word wrapping via `TextMeasurer`, table column fitting, two-pass headers/footers (`Page X of Y`), missing-image placeholders, and optional TrueType font loading.

---

## 1. Overview
**14-PDF-Generator-App** separates Markdown-lite AST parsing (`MarkdownLiteParser`, `MarkdownDocument`) from abstract font-width measurement and pagination (`LayoutEngine`, `TextMeasurer`, `PageConfig`) and PDF rendering (`PdfWriter`). It has zero dependencies or shared code with any other project in this repository.

---

## 2. Problem Statement
Hand-written PDF scripts often overflow long unbroken words past right margins, distort wide pipe tables off the edge of the page, crash fatally on missing image files, or fail to render `"Page X of Y"` footers cleanly across paginated content.

---

## 3. Objectives
- Parse `#`/`##`/`###` headings, paragraphs, unordered/ordered lists, `---` rules, pipe tables, `![](path)` images, and `\pagebreak` markers cleanly (`MarkdownLiteParser`).
- Measure line wrap points through an injectable `TextMeasurer` interface (real `PDFont` metrics in production; fixed-width fake in unit tests) while splitting unbroken words exceeding line width cleanly.
- Scale wide table columns automatically within printable page margins and render multi-page headers, footers (`Page X of Y`), and document metadata.
- Support built-in Helvetica (`Standard14Fonts`) and optional `--font file.ttf` Unicode fonts while handling missing images gracefully via placeholder frames and recorded warnings.

---

## 4. Features
- **Markdown-Lite AST (`MarkdownLiteParser`)**: Validates non-empty input and converts Markdown blocks to typed sealed AST records.
- **Responsive Word Wrap & Table Sizing (`LayoutEngine`)**: Wraps unbroken tokens char-by-char and clamps multi-column tables cleanly inside `A4` or `Letter` content margins.
- **Two-Pass PDF Rendering (`PdfWriter`)**: Renders headers, footers (`Page X of Y`), real embedded PNG/JPG images, missing-image bordered placeholders, and `PDDocumentInformation` metadata.
- **CLI Options**: Supports `--page A4|Letter`, `--margin <pts>`, `--font <ttf>`, `--title "..."`, and built-in `--demo`.

---

## 5. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — `sealed interface Block` & `DrawOp` records, pattern-matching `switch`, text blocks.
- **PDF Engine**: Apache PDFBox (`org.apache.pdfbox:pdfbox:3.0.8`) — required by spec for font metrics, PDF stream emission, and PDF inspection in tests.
- **Packaging & Quality**: `maven-shade-plugin` (`3.6.2`), JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Internet / External Service Required**: No.

---

## 6. Folder Structure
```text
14-PDF-Generator-App/
├── config/checkstyle.xml
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/java/dev/javaprojects/pdfgen/
    │   ├── LayoutEngine.java
    │   ├── Main.java
    │   ├── MarkdownDocument.java
    │   ├── MarkdownLiteParser.java
    │   ├── PageConfig.java
    │   ├── PdfGenException.java
    │   ├── PdfWriter.java
    │   └── TextMeasurer.java
    └── test/java/dev/javaprojects/pdfgen/
        └── PdfGeneratorTest.java
```

---

## 7. Prerequisites
- **JDK 21+** (`java` and `javac`)
- No database or internet access required

---

## 8. Build and Run

### Windows (PowerShell / CMD)
```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp clean verify -Pquality
java -jar target\pdf-generator-app-1.0.0.jar --demo
java -jar target\pdf-generator-app-1.0.0.jar input.md -o out.pdf --page A4 --margin 54
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/pdf-generator-app-1.0.0.jar --demo
java -jar target/pdf-generator-app-1.0.0.jar input.md -o out.pdf --page A4 --margin 54
```

---

## 9. Testing Instructions
```bash
./mvnw -B -ntp clean verify -Pquality
```
JaCoCo line coverage across all non-`Main` classes is `411/502` lines (`81.9%`). Tests verify AST parsing, empty input error handling, fake fixed-width word wrap + unbroken long-word splitting, wide table shrinking, missing-image placeholders/warnings, `%PDF-` header magic bytes, and re-opening generated PDFs via `Loader.loadPDF` + `PDFTextStripper` to assert page counts and `"Page X of Y"` footers.

---

## 10. Demo Evidence
Captured from real invocations of `target\pdf-generator-app-1.0.0.jar`:

```text
> java -jar target\pdf-generator-app-1.0.0.jar --demo
PDF Demo -> Header=%PDF- | Pages=2 | Bytes=1832 | Warnings=[Missing or unreadable image: missing_diagram.png]

> java -jar target\pdf-generator-app-1.0.0.jar empty.md -o out.pdf
PDF error: Markdown input must not be empty
(Exit code: 1)
```

---

## 11. Known Limitations (Font & Encoding)
- Built-in Standard 14 Helvetica (`PDType1Font`) uses `WinAnsiEncoding`; non-Latin scripts (such as CJK, Cyrillic, or emoji) and unsupported symbols are transliterated or substituted with `'?'` unless a TrueType font is supplied via `--font path/to/font.ttf`.
- Custom inline bold/italic spans inside paragraph bodies are rendered as literal text (`Markdown-lite` block parser focuses on block structure, headings, lists, rules, tables, images, and `\pagebreak`).

---

## 12. Testing Status
- **Built**: Yes (`maven.compiler.release=21` compiled with `JBR-25.0.2`, `-Xlint:all -Werror`, zero warnings; Checkstyle + SpotBugs `-Pquality` passed with 0 findings).
- **Run**: Yes (`--demo` rendering 2-page PDF with missing image warning, and 0-byte file CLI error exit `1`).
- **Tested**: 2 / 2 JUnit 5 test suites passed (0 failed, 0 skipped), including re-opening real generated PDFs with PDFBox `Loader.loadPDF`.
- **Unverified**: CLI `--font <file.ttf>` path against an external TrueType file (built-in Helvetica tested end-to-end).
