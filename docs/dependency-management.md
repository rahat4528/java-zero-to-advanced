# Dependency Management Guide

Every project in `java-zero-to-advanced` is standalone with zero shared parent POM or internal library modules.

---

## 1. JDK-First Philosophy

Projects rely on the **Java 21 Standard Library** first:
- Collections, Streams, `Optional`, `BigDecimal`, `java.time`
- NIO.2 (`java.nio.file`, `WatchService`, `ByteBuffer`)
- Networking (`java.net.http.HttpClient`, `com.sun.net.httpserver.HttpServer`, `Socket`/`ServerSocket`, `DatagramChannel`)
- GUI (`javax.swing`, `java.awt`), Sound (`javax.sound.sampled`), XML (`javax.xml.stream`), Compiler (`javax.tools`), Cryptography (`javax.crypto`, `java.security`)

Third-party dependencies are introduced only where a specification clearly requires them, with no Spring and no Lombok.

---

## 2. Maven Wrapper & Version Pinning

- Every project includes `mvnw`, `mvnw.cmd`, and `.mvn/wrapper/maven-wrapper.properties` (Maven Wrapper `3.3.4` downloading Apache Maven `3.9.16`).
- Every dependency and Maven plugin version is pinned explicitly in `<properties>` inside that project's `pom.xml` using verified releases from Maven Central.
- Projects with zero runtime dependencies package cleanly via `maven-jar-plugin` with a `Main-Class` manifest; projects with runtime dependencies build a runnable uber-JAR via `maven-shade-plugin`.

---

## 3. Approved Third-Party Libraries (When Needed)

| Library | Maven Coordinate | Used When |
|---|---|---|
| JUnit 5 | `org.junit.jupiter:junit-jupiter` | Unit, integration, and stress tests (all projects) |
| AssertJ (optional) | `org.assertj:assertj-core` | Fluent assertions where helpful |
| SQLite JDBC | `org.xerial:sqlite-jdbc` | Embedded relational persistence |
| Jackson | `com.fasterxml.jackson.core:jackson-databind` | JSON serialization & parsing |
| Bouncy Castle | `org.bouncycastle:bcprov-jdk18on` | Argon2id password hashing / PKCS#8 encryption |
| Apache PDFBox | `org.apache.pdfbox:pdfbox` | PDF creation and text extraction |
| Tess4J | `net.sourceforge.tess4j:tess4j` | Tesseract OCR bindings |
| OpenCV Java | `org.openpnp:opencv` | Face detection / recognition pipelines |
| Vosk Java | `com.alphacephei:vosk` | Offline speech recognition |
| jSerialComm | `com.fazecast:jSerialComm` | Serial NMEA GPS port reading |
| commonmark-java | `org.commonmark:commonmark` | Markdown-to-HTML rendering |
| JFreeChart | `org.jfree:jfreechart` | Financial/analytics Swing charts |
| picocli | `info.picocli:picocli` | Multi-subcommand CLIs |
| MP3 SPI / JLayer | `com.googlecode.soundlibs:mp3spi`, `javazoom:jlayer` | Optional MP3 decoding via `AudioSystem` SPI |

---

## 4. Native Libraries, Models, and Datasets

Large binaries, ONNX/Haar/Vosk models, tessdata traineddata files, and native shared libraries are **never committed** to the repository. Projects requiring them provide deterministic `scripts/fetch_*.sh` and `scripts/fetch_*.ps1` downloaders with SHA-256 verification, and implement clean Java interfaces + in-memory/file fakes so tests remain fast and reproducible.
