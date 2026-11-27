package dev.javaprojects.codeeditor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.GraphicsEnvironment;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CodeEditorTest {
  @Test
  void tokenizerHandlesBlockCommentsTextBlocksAndSlashSlashInsideStrings() {
    LanguageDefinition java = LanguageDefinition.loadBundledAll().get(0);
    String snippet =
        """
        /* block starts
           continues here */ public int x = 7;
        String url = "https://example.org/a";
        String html = \"\"\"
          <tag> // still inside text block
          \"\"\";
        """;

    List<Tokenizer.LineResult> lines = Tokenizer.tokenizeAll(snippet, java);
    assertEquals(Tokenizer.LineState.IN_BLOCK_COMMENT, lines.get(0).endState());
    assertEquals(Tokenizer.LineState.NORMAL, lines.get(1).endState());
    assertTrue(
        lines.get(1).spans().stream().anyMatch(s -> s.kind() == Tokenizer.TokenKind.KEYWORD));

    // Line 2 string contains "//" -> entire quoted literal stays STRING, NOT COMMENT
    assertTrue(lines.get(2).spans().stream().anyMatch(s -> s.kind() == Tokenizer.TokenKind.STRING));
    assertFalse(lines.get(2).spans().stream().anyMatch(s -> s.kind() == Tokenizer.TokenKind.COMMENT));

    // Text block spans lines 3..5 cleanly
    assertEquals(Tokenizer.LineState.IN_TEXT_BLOCK, lines.get(3).endState());
    assertEquals(Tokenizer.LineState.IN_TEXT_BLOCK, lines.get(4).endState());
    assertEquals(Tokenizer.LineState.NORMAL, lines.get(5).endState());
    assertTrue(
        lines.get(4).spans().stream().anyMatch(s -> s.kind() == Tokenizer.TokenKind.TEXT_BLOCK));

    // Incremental re-highlighting stops early once states converge
    List<String> edited = new ArrayList<>(Arrays.asList(snippet.split("\n", -1)));
    List<Tokenizer.LineResult> cache = new ArrayList<>(lines);
    edited.set(2, "String url = \"https://updated.org\";");
    int relexed = Tokenizer.rehighlightFromLine(edited, 2, cache, java);
    assertTrue(relexed <= 2, "Expected early convergence, got " + relexed);
  }

  @Test
  void languageJsonValidationRejectsInvalidSchemasAndRegexes() {
    assertThrows(EditorException.class, () -> LanguageDefinition.parseJson(""));
    assertThrows(EditorException.class, () -> LanguageDefinition.parseJson("[]"));
    assertThrows(
        EditorException.class,
        () -> LanguageDefinition.parseJson("{\"name\":\"\",\"extensions\":[]}"));
    assertThrows(
        EditorException.class,
        () ->
            LanguageDefinition.parseJson(
                """
                {
                  "name": "Bad",
                  "extensions": [".bad"],
                  "keywords": ["if"],
                  "blockCommentStart": "/*",
                  "blockCommentEnd": "",
                  "stringDelimiter": "\""
                }
                """));
    assertThrows(
        EditorException.class,
        () ->
            LanguageDefinition.parseJson(
                """
                {
                  "name": "BadRegex",
                  "extensions": [".x"],
                  "keywords": ["if"],
                  "stringDelimiter": "\"",
                  "numberPattern": "[unclosed"
                }
                """));
  }

  @Test
  void findEngineRegexAndReplaceAllCountsWork() {
    String sample = "foo fooBar FOO foo_1 foo";
    List<FindEngine.Match> exactWord = FindEngine.findAll(sample, "foo", false, true, true);
    assertEquals(2, exactWord.size());

    List<FindEngine.Match> regexHits =
        FindEngine.findAll(sample, "foo(?:_\\d+|Bar)?", true, false, false);
    assertEquals(5, regexHits.size());

    FindEngine.ReplaceResult replaced =
        FindEngine.replaceAll("num=12, num=34", "num=(\\d+)", "val:$1", true, true, false);
    assertEquals(2, replaced.replacementCount());
    assertEquals("val:12, val:34", replaced.text());

    assertThrows(
        EditorException.class, () -> FindEngine.findAll("abc", "(unclosed", true, false, false));
  }

  @Test
  void documentIoPreservesUtf8BomAndCrlfRoundTrip(@TempDir Path tempDir) throws Exception {
    Path file = tempDir.resolve("win_bom.java");
    String content = "line1\nline2 // café\n";
    DocumentIO.save(file, content, true, DocumentIO.EolStyle.CRLF);

    byte[] raw = Files.readAllBytes(file);
    assertEquals((byte) 0xEF, raw[0]);
    assertEquals((byte) 0xBB, raw[1]);
    assertEquals((byte) 0xBF, raw[2]);
    String rawDecoded = new String(raw, 3, raw.length - 3, StandardCharsets.UTF_8);
    assertTrue(rawDecoded.contains("line1\r\nline2 // café\r\n"));

    DocumentIO.LoadedDocument loaded = DocumentIO.load(file);
    assertTrue(loaded.hasUtf8Bom());
    assertEquals(DocumentIO.EolStyle.CRLF, loaded.eolStyle());
    assertEquals(content, loaded.text());
  }

  @Test
  void bracketMatchingSkipsStringsCommentsAndTextBlocksAndIndentCommentsWork() {
    LanguageDefinition java = LanguageDefinition.loadBundledAll().get(0);
    String code =
        """
        void f() {
          String s = "}"; // } ignored
          if (a) {
            return;
          }
        }
        """;
    int outerOpen = code.indexOf('{');
    int outerClose = code.lastIndexOf('}');
    assertEquals(outerClose, EditorAlgorithms.findMatchingBracket(code, outerOpen, java));
    assertEquals(outerOpen, EditorAlgorithms.findMatchingBracket(code, outerClose, java));
    // Bracket inside string should be ignored cleanly
    assertEquals(-1, EditorAlgorithms.findMatchingBracket(code, code.indexOf("\"}\"") + 1, java));

    assertEquals("    ", EditorAlgorithms.computeAutoIndent("  if (x) {", 10));
    String commented = EditorAlgorithms.toggleLineComments("int a = 1;\nint b = 2;", 0, 15, java);
    assertEquals("// int a = 1;\n// int b = 2;", commented);
    String uncommented = EditorAlgorithms.toggleLineComments(commented, 0, commented.length(), java);
    assertEquals("int a = 1;\nint b = 2;", uncommented);
  }

  @Test
  void swingEditorFrameLoadsFileAndDisposesOnEdt(@TempDir Path tempDir) throws Exception {
    Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Requires display");
    Path sampleFile =
        Files.writeString(
            tempDir.resolve("Hello.java"), "public class Hello {}\n", StandardCharsets.UTF_8);
    Settings settings = new Settings(tempDir.resolve("settings.json"));
    AtomicReference<EditorFrame> ref = new AtomicReference<>();

    SwingUtilities.invokeAndWait(
        () -> {
          EditorFrame frame = new EditorFrame(settings);
          frame.openFile(sampleFile);
          ref.set(frame);
          assertEquals(2, frame.tabCount());
          frame.disposeForTest();
        });
    assertFalse(ref.get().isDisplayable());
  }
}
