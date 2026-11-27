package dev.javaprojects.voicecommand;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.TargetDataLine;
import org.vosk.LibVosk;
import org.vosk.LogLevel;
import org.vosk.Model;

/**
 * Microphone-backed Vosk offline recognizer using a restricted command grammar and extracting
 * mean word confidence from Vosk's JSON result payload.
 */
public final class VoskRecognizer implements Recognizer {
  /** Sample rate expected by Vosk small English models (16 kHz mono 16-bit PCM). */
  public static final float SAMPLE_RATE = 16000.0f;

  /** Restricted grammar JSON constraining recognition to assistant phrases, numbers, and [unk]. */
  public static final String RESTRICTED_GRAMMAR =
      """
      ["what time is it", "what is the date", "add note", "list notes", "open notes", \
      "set timer", "for", "minute", "minutes", "help", "stop listening", \
      "please", "could you", "would you", "a", "one", "two", "three", "four", \
      "five", "six", "seven", "eight", "nine", "ten", "fifteen", "twenty", "thirty", \
      "forty", "fifty", "buy milk", "call alice", "finish report", "[unk]"]\
      """;

  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final AudioFormat AUDIO_FORMAT =
      new AudioFormat(SAMPLE_RATE, 16, 1, true, false);

  private final Model model;
  private final org.vosk.Recognizer recognizer;
  private final TargetDataLine microphone;

  /** Opens the Vosk model at {@code modelDir} and claims the system audio capture line. */
  public VoskRecognizer(Path modelDir) {
    Objects.requireNonNull(modelDir, "modelDir");
    if (!Files.isDirectory(modelDir)) {
      throw new VoiceException(
          "Vosk model directory not found: "
              + modelDir
              + ". Run scripts/fetch_vosk_model.(sh|ps1) or use --text mode.");
    }
    DataLine.Info info = new DataLine.Info(TargetDataLine.class, AUDIO_FORMAT);
    if (!AudioSystem.isLineSupported(info)) {
      throw new VoiceException("No compatible 16 kHz microphone TargetDataLine available");
    }
    Model loadedModel = null;
    org.vosk.Recognizer voskRec = null;
    TargetDataLine line = null;
    try {
      LibVosk.setLogLevel(LogLevel.WARNINGS);
      loadedModel = new Model(modelDir.toAbsolutePath().toString());
      voskRec = new org.vosk.Recognizer(loadedModel, SAMPLE_RATE, RESTRICTED_GRAMMAR);
      voskRec.setWords(true);
      line = (TargetDataLine) AudioSystem.getLine(info);
      line.open(AUDIO_FORMAT);
      line.start();
      this.model = loadedModel;
      this.recognizer = voskRec;
      this.microphone = line;
    } catch (IOException | LineUnavailableException | UnsatisfiedLinkError ex) {
      closeQuietly(line, voskRec, loadedModel);
      throw new VoiceException("Failed initializing microphone Vosk recognizer: " + ex.getMessage(),
          ex);
    }
  }

  /** Checks whether both a populated model folder and a 16 kHz capture line are present. */
  public static boolean isHardwareAndModelReady(Path modelDir) {
    if (modelDir == null || !Files.isDirectory(modelDir)) {
      return false;
    }
    DataLine.Info info = new DataLine.Info(TargetDataLine.class, AUDIO_FORMAT);
    return AudioSystem.isLineSupported(info);
  }

  /** Parses Vosk JSON output into transcript text plus mean word confidence (`1.0` if omitted). */
  public static RecognitionResult parseVoskJson(String json) {
    if (json == null || json.isBlank()) {
      return new RecognitionResult("", 0.0, false);
    }
    try {
      JsonNode root = MAPPER.readTree(json);
      String text = root.path("text").asText("").trim();
      if (text.isEmpty()) {
        return new RecognitionResult("", 0.0, false);
      }
      JsonNode words = root.get("result");
      if (words == null || !words.isArray() || words.isEmpty()) {
        return new RecognitionResult(text, 1.0, false);
      }
      double sum = 0.0;
      int count = 0;
      for (JsonNode word : words) {
        JsonNode confNode = word.get("conf");
        if (confNode != null && confNode.isNumber()) {
          sum += confNode.asDouble();
          count++;
        }
      }
      double avg = count == 0 ? 1.0 : sum / count;
      return new RecognitionResult(text, avg, false);
    } catch (IOException ex) {
      throw new VoiceException("Malformed Vosk recognizer JSON: " + ex.getMessage(), ex);
    }
  }

  @Override
  public RecognitionResult nextCommand() {
    byte[] buffer = new byte[4096];
    while (true) {
      int read = microphone.read(buffer, 0, buffer.length);
      if (read < 0) {
        return RecognitionResult.eof();
      }
      if (read > 0 && recognizer.acceptWaveForm(buffer, read)) {
        RecognitionResult parsed = parseVoskJson(recognizer.getResult());
        if (!parsed.text().isBlank() && !"[unk]".equalsIgnoreCase(parsed.text())) {
          return parsed;
        }
      }
    }
  }

  @Override
  public void close() {
    closeQuietly(microphone, recognizer, model);
  }

  private static void closeQuietly(
      TargetDataLine line, org.vosk.Recognizer rec, Model mod) {
    if (line != null) {
      line.stop();
      line.close();
    }
    if (rec != null) {
      rec.close();
    }
    if (mod != null) {
      mod.close();
    }
  }
}
