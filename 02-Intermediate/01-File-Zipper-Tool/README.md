# 01-File-Zipper-Tool

A Java 21 command-line ZIP archive manager built with `java.util.zip`, providing recursive compression (`-l 0..9`), UTF-8 entry names, mtime preservation, terminal progress bars, CRC-32 verification, and Zip-Slip path sanitization.

---

## 1. Overview
**01-File-Zipper-Tool** implements `create`, `extract`, `list`, and `test` archive subcommands cleanly separated into `CliParser`, `ArchiveWriter`, `ArchiveReader`, `PathSanitizer`, and `ProgressReporter`. Archives store relative forward-slash paths and empty directories while guarding destinations against Zip-Slip escapes and unintended overwrites.

---

## 2. Problem Statement
Naive `ZipInputStream` extraction tools are vulnerable to directory traversal (`../../etc/passwd`, Windows drive letters, absolute paths), silently overwrite existing files, skip CRC-32 payload verification on `ZipFile.getInputStream`, or omit empty directories.

---

## 3. Objectives
- Support `create <out.zip> <paths...> [-l 0..9] [--force]`, `extract <zip> [-o dir] [--force]`, `list <zip>`, and `test <zip>`.
- Preserve relative `/` paths, empty folders, UTF-8 names, and modified timestamps (`mtime`).
- Enforce overwrite protection (`--force` required) on both archive creation and extraction.
- Sanitize every extracted entry against `..`, NUL bytes, leading slashes, Windows drive prefixes, and root escapes.
- Verify full entry streams and CRC-32 checksums in `test`.

---

## 4. Features
- **Zip-Slip Protection (`PathSanitizer`)**: Blocks traversal segments, drive prefixes, absolute paths, and normalized escapes outside the extraction root.
- **Explicit CRC-32 Integrity Check (`ArchiveReader.test`)**: Reads all uncompressed bytes per entry and compares computed CRC-32 against stored entry CRC values alongside `ZipException` checks.
- **Empty Directory & `mtime` Preservation**: Writes directory entries ending in `/` and restores entry last-modified timestamps upon extraction.
- **Atomic Temp Archive Creation**: Streams compressed output into a sibling temp file before moving into the destination archive path.

---

## 5. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — sealed `CliParser.Command` variants and `ArchiveEntryInfo` / `IntegrityReport` records.
- **Core APIs**: `java.util.zip` (`ZipOutputStream`, `ZipInputStream`, `ZipFile`, `CRC32`), `java.nio.file` — standard JDK only.
- **Testing & Quality**: JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google-style Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Database Required**: No.
- **Internet / External Service Required**: No.

---

## 6. Folder Structure
```text
01-File-Zipper-Tool/
├── config/checkstyle.xml
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/java/dev/javaprojects/zipper/
    │   ├── ArchiveEntryInfo.java
    │   ├── ArchiveReader.java
    │   ├── ArchiveWriter.java
    │   ├── CliParser.java
    │   ├── Main.java
    │   ├── PathSanitizer.java
    │   ├── ProgressReporter.java
    │   └── ZipperException.java
    └── test/java/dev/javaprojects/zipper/
        └── ZipperTest.java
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
java -jar target\file-zipper-tool-1.0.0.jar create out.zip src -l 9
java -jar target\file-zipper-tool-1.0.0.jar list out.zip
java -jar target\file-zipper-tool-1.0.0.jar test out.zip
java -jar target\file-zipper-tool-1.0.0.jar extract out.zip -o extracted
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/file-zipper-tool-1.0.0.jar create out.zip src -l 9
java -jar target/file-zipper-tool-1.0.0.jar list out.zip
java -jar target/file-zipper-tool-1.0.0.jar test out.zip
java -jar target/file-zipper-tool-1.0.0.jar extract out.zip -o extracted
```

---

## 9. Testing Instructions
```bash
./mvnw -B -ntp clean verify -Pquality
```
JaCoCo line coverage across all non-`Main` classes: `279/337` lines (`82.8%`). Tests cover random binary, empty file, empty directory, UTF-8 names (`café-résumé.txt`), 10 MB files, flipped-byte CRC failures, 4 Zip-Slip vectors, overwrite protection with/without `--force`, missing inputs, and compression level `0` vs `9`.

---

## 10. Demo Evidence
Captured from running `create -l 9`, `list`, `test`, and `extract` with `file-zipper-tool-1.0.0.jar`:

```text
[====================] 100% (src/notes/utf8-note.txt)
Created ...\sample.zip (5 entries, level 9)
SIZE         COMPRESSED   CRC32      NAME
0            2            00000000   src/
0            2            00000000   src/empty_dir/
32           34           1E34913A   src/hello.txt
0            2            00000000   src/notes/
18           20           C4B30172   src/notes/utf8-note.txt
Total entries: 5
[====================] 100% (verified)
OK: 5 entries tested, 50 uncompressed bytes verified.
[====================] 100% (src/notes/utf8-note.txt)
Extracted 5 entries to ...\out
```

---

## 11. Known Limitations
- Standard ZIP DOS timestamps store modification times with 2-second granularity.
- ZIP encryption and symlink preservation are outside scope (entries store files and directories cleanly as regular filesystem nodes).

---

## 12. Testing Status
- **Built**: Yes (`maven.compiler.release=21` compiled with `JBR-25.0.2`, `-Xlint:all -Werror`, zero warnings; Checkstyle + SpotBugs `-Pquality` passed with 0 findings).
- **Run**: Yes (`create`, `list`, `test`, and `extract` subcommands verified end-to-end on runnable JAR).
- **Tested**: 4 / 4 JUnit 5 tests passed (0 failed, 0 skipped).
- **Unverified**: None.
