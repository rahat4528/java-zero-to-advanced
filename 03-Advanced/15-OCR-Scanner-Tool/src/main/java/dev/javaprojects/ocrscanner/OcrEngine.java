package dev.javaprojects.ocrscanner;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import net.sourceforge.tess4j.ITessAPI;
import net.sourceforge.tess4j.Tesseract;
import net.sourceforge.tess4j.Word;

/** Pluggable OCR backend abstraction with Tess4J real wrapper and deterministic fake. */
public interface OcrEngine {

  /** Recognized word bounding box and confidence score ({@code 0..100}). */
  record OcrWord(String text, int left, int top, int width, int height, float confidence) {}

  /** Full page OCR result carrying concatenated text and individual word boxes. */
  record OcrResult(String fullText, List<OcrWord> words) {
    /** Ensures immutable list copy. */
    public OcrResult {
      words = List.copyOf(Objects.requireNonNull(words, "words"));
    }
  }

  /** Performs OCR over a preprocessed image cleanly. */
  OcrResult recognize(BufferedImage image, String language);

  /** Native Tesseract OCR implementation backed by {@code net.sourceforge.tess4j:tess4j}. */
  final class Tess4jOcrEngine implements OcrEngine {
    private final Path tessdataDir;

    /** Constructs a Tess4J wrapper reading {@code *.traineddata} models from {@code tessdataDir}. */
    public Tess4jOcrEngine(Path tessdataDir) {
      this.tessdataDir = Objects.requireNonNull(tessdataDir, "tessdataDir");
    }

    /** Returns true when {@code tessdata/<lang>.traineddata} exists on disk. */
    public boolean hasLanguageModel(String language) {
      return Files.isRegularFile(tessdataDir.resolve(language + ".traineddata"));
    }

    @Override
    public OcrResult recognize(BufferedImage image, String language) {
      Objects.requireNonNull(image, "image");
      Objects.requireNonNull(language, "language");
      if (!hasLanguageModel(language)) {
        throw new OcrException(
            1,
            "Missing tessdata model '"
                + language
                + ".traineddata' in "
                + tessdataDir
                + ". Run scripts/fetch_tessdata.ps1 or .sh first.");
      }
      try {
        Tesseract instance = new Tesseract();
        instance.setDatapath(tessdataDir.toAbsolutePath().toString());
        instance.setLanguage(language);
        List<Word> rawWords =
            instance.getWords(image, ITessAPI.TessPageIteratorLevel.RIL_WORD);
        List<OcrWord> mapped = new ArrayList<>(rawWords.size());
        StringBuilder full = new StringBuilder();
        for (Word w : rawWords) {
          String txt = w.getText() == null ? "" : w.getText().trim();
          if (!txt.isEmpty()) {
            var box = w.getBoundingBox();
            mapped.add(
                new OcrWord(txt, box.x, box.y, box.width, box.height, w.getConfidence()));
            if (full.length() > 0) {
              full.append(' ');
            }
            full.append(txt);
          }
        }
        return new OcrResult(full.toString(), mapped);
      } catch (RuntimeException | UnsatisfiedLinkError | NoClassDefFoundError ex) {
        throw new OcrException(1, "Native Tesseract runtime failed: " + ex.getMessage(), ex);
      }
    }
  }

  /** Deterministic offline OCR engine used for tests and {@code --demo} without native Tesseract. */
  final class FakeOcrEngine implements OcrEngine {
    private final List<OcrWord> scriptedWords;

    /** Creates a deterministic fake engine returning fixed recognized words. */
    public FakeOcrEngine(List<OcrWord> scriptedWords) {
      this.scriptedWords = List.copyOf(Objects.requireNonNull(scriptedWords, "scriptedWords"));
    }

    @Override
    public OcrResult recognize(BufferedImage image, String language) {
      Objects.requireNonNull(image, "image");
      StringBuilder text = new StringBuilder();
      for (OcrWord w : scriptedWords) {
        if (text.length() > 0) {
          text.append(' ');
        }
        text.append(w.text());
      }
      return new OcrResult(text.toString(), scriptedWords);
    }
  }
}
