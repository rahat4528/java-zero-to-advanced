package dev.javaprojects.compilerui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Deterministic unit and integration tests for 07-Java-Compiler-UI. */
final class JavaCompilerUiTest {

  @Test
  void deliberateErrorProducesStructuredDiagnostics(@TempDir Path tempDir) throws IOException {
    Path bad = tempDir.resolve("Broken.java");
    Files.writeString(
        bad,
        """
        public class Broken {
          public static void main(String[] args) {
            int value = "not an int";
          }
        }
        """,
        StandardCharsets.UTF_8);

    CompilerService service = new CompilerService();
    CompilerService.CompileResult result =
        service.compile(List.of(bad), CompileFlagPreset.defaultJava21(), tempDir.resolve("out"));

    assertFalse(result.success());
    assertFalse(result.diagnostics().isEmpty());
    DiagnosticItem first = result.diagnostics().get(0);
    assertEquals(DiagnosticItem.Severity.ERROR, first.severity());
    assertEquals(3L, first.line());
    assertTrue(first.column() > 0);
  }

  @Test
  void cliJavacParserHandlesWindowsSpacesAndNotes() {
    String fixture =
        """
        C:\\Users\\Alice Smith\\My Project\\Demo App.java:14: error: ';' expected
            System.out.println("hi")
                                    ^
        /tmp/my src/Helper.java:8:3: warning: [rawtypes] found raw type: List
        Note: Some input files use unchecked or unsafe operations.
        1 error
        1 warning
        """;

    List<DiagnosticItem> items = JavacOutputParser.parse(fixture);
    assertEquals(3, items.size());

    DiagnosticItem err = items.get(0);
    assertEquals(DiagnosticItem.Severity.ERROR, err.severity());
    assertEquals(14L, err.line());
    assertEquals(29L, err.column());
    assertTrue(err.file().toString().contains("Alice Smith"));

    DiagnosticItem warn = items.get(1);
    assertEquals(DiagnosticItem.Severity.WARNING, warn.severity());
    assertEquals(8L, warn.line());
    assertEquals(3L, warn.column());

    DiagnosticItem note = items.get(2);
    assertEquals(DiagnosticItem.Severity.NOTE, note.severity());
  }

  @Test
  void spacesInPathsCompileAndRunCleanly(@TempDir Path tempDir) throws IOException {
    Path spacedSrc = tempDir.resolve("My Project Folder").resolve("src dir");
    Path spacedOut = tempDir.resolve("out folder with spaces");
    Files.createDirectories(spacedSrc);

    Path javaFile = spacedSrc.resolve("SpaceRunner.java");
    Files.writeString(
        javaFile,
        """
        package demo.spaced;
        import java.io.BufferedReader;
        import java.io.InputStreamReader;
        import java.nio.charset.StandardCharsets;

        public class SpaceRunner {
          public static void main(String[] args) throws Exception {
            BufferedReader reader =
                new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
            String line = reader.readLine();
            System.out.println("ECHO:" + line);
          }
        }
        """,
        StandardCharsets.UTF_8);

    List<MainClassFinder.MainEntry> entries = MainClassFinder.findMainClasses(List.of(javaFile));
    assertEquals(1, entries.size());
    assertEquals("demo.spaced.SpaceRunner", entries.get(0).binaryClassName());
    assertTrue(entries.get(0).publicStatic());

    CompilerService service = new CompilerService();
    CompilerService.CompileResult compileRes =
        service.compile(List.of(javaFile), CompileFlagPreset.defaultJava21(), spacedOut);
    assertTrue(compileRes.success(), compileRes.rawOutput());

    ProcessRunner runner = new ProcessRunner();
    ProcessRunner.RunResult runRes =
        runner.run(
            spacedSrc,
            spacedOut,
            entries.get(0).binaryClassName(),
            CompileFlagPreset.defaultJava21(),
            Duration.ofSeconds(10),
            "hello world\n",
            (kind, chunk) -> {});

    assertFalse(runRes.timedOut());
    assertEquals(0, runRes.exitCode());
    assertTrue(runRes.stdout().contains("ECHO:hello world"));
  }

  @Test
  void lexerHandlesTextBlocksUnicodeEscapesAndSlashesInStrings() {
    String code =
        """
        String url = "https://example.org/a//b";
        int \\u0078 = 42;
        String tb = \"\"\"
            line1 // still string
            escaped \\\"\"\" inside
            \"\"\";
        // trailing line comment
        """;

    List<JavaLexer.Token> tokens = JavaLexer.tokenize(code);
    assertTrue(
        tokens.stream()
            .anyMatch(
                t ->
                    t.type() == JavaLexer.TokenType.STRING
                        && t.lexeme().contains("https://example.org/a//b")));
    assertTrue(
        tokens.stream()
            .anyMatch(t -> t.type() == JavaLexer.TokenType.IDENTIFIER && "x".equals(t.lexeme())));
    assertTrue(
        tokens.stream()
            .anyMatch(
                t ->
                    t.type() == JavaLexer.TokenType.TEXT_BLOCK
                        && t.lexeme().contains("line1 // still string")));
    assertEquals(
        1L,
        tokens.stream().filter(t -> t.type() == JavaLexer.TokenType.COMMENT_LINE).count());
  }

  @Test
  void infiniteLoopKillsProcessTreeWithinTimeout(@TempDir Path tempDir) throws IOException {
    Path src = tempDir.resolve("HangApp.java");
    Path out = tempDir.resolve("out");
    Files.writeString(
        src,
        """
        public class HangApp {
          public static void main(String[] args) throws Exception {
            System.out.println("STARTED");
            System.out.flush();
            while (true) {
              Thread.sleep(50);
            }
          }
        }
        """,
        StandardCharsets.UTF_8);

    CompilerService service = new CompilerService();
    CompilerService.CompileResult compiled =
        service.compile(List.of(src), CompileFlagPreset.defaultJava21(), out);
    assertTrue(compiled.success());

    ProcessRunner runner = new ProcessRunner();
    ProcessRunner.RunResult runRes =
        runner.run(
            tempDir,
            out,
            "HangApp",
            CompileFlagPreset.defaultJava21(),
            Duration.ofMillis(450),
            "",
            (kind, chunk) -> {});

    assertTrue(runRes.timedOut());
    assertTrue(runRes.durationMs() < 5000);
  }

  @Test
  void missingMainClassAndCliJavacFallbackWork(@TempDir Path tempDir) throws IOException {
    Path util = tempDir.resolve("NoMainHere.java");
    Files.writeString(util, "public class NoMainHere { int add(int a, int b) { return a + b; } }");
    assertTrue(MainClassFinder.findMainClasses(List.of(util)).isEmpty());

    CompilerService service = new CompilerService();
    CompilerService.CompileResult cliOk =
        service.compileWithCliJavac(
            CompilerService.detectSiblingJavac(),
            List.of(util),
            new CompileFlagPreset("17", true, true, false),
            tempDir.resolve("cli-out"));
    assertTrue(cliOk.success(), cliOk.rawOutput());
  }

  @Test
  void swingCompilerFrameSmokeTest(@TempDir Path tempDir) throws Exception {
    Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
    Path sample = tempDir.resolve("UiSample.java");
    Files.writeString(
        sample,
        "public class UiSample { public static void main(String[] args) {} }\n",
        StandardCharsets.UTF_8);

    SwingUtilities.invokeAndWait(
        () -> {
          CompilerFrame frame = new CompilerFrame(sample);
          frame.setVisible(true);
          frame.dispose();
        });
  }
}
