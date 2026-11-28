package dev.javaprojects.digitalsignature;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.GraphicsEnvironment;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Deterministic tests for cryptographic file signing, 100 MB streaming, and signature pad rendering. */
final class DigitalSignatureTest {

  private static final Clock FIXED_CLOCK =
      Clock.fixed(Instant.parse("2026-01-15T12:30:00Z"), ZoneOffset.UTC);

  @Test
  void allThreeAlgorithmsRoundTripTamperWrongKeyAndPassphrase(@TempDir Path tempDir)
      throws IOException {
    PemKeyStore store = new PemKeyStore(10_000);
    FileSigner signer = new FileSigner(store, FIXED_CLOCK);
    Path payload = tempDir.resolve("document.bin");
    Files.writeString(payload, "Fictional confidential manifest\n", StandardCharsets.UTF_8);

    Path emptyFile = tempDir.resolve("empty.bin");
    Files.createFile(emptyFile);

    for (SignatureAlgorithm algo : SignatureAlgorithm.values()) {
      char[] pass = "test-passphrase-123".toCharArray();
      Path priv = tempDir.resolve(algo.id() + ".key.pem");
      Path pub = tempDir.resolve(algo.id() + ".pub.pem");
      store.saveKeyPair(store.generateKeyPair(algo), priv, pub, pass);

      Path envFile = tempDir.resolve(algo.id() + ".sig.json");
      SignatureEnvelope env = signer.sign(payload, priv, pub, pass, algo);
      env.writeToFile(envFile);
      assertEquals("2026-01-15T12:30:00Z", env.timestamp());

      FileSigner.VerifyResult ok = signer.verify(payload, envFile, pub);
      assertTrue(ok.valid(), ok.message());
      assertEquals(0, Main.run(
          new String[] {"verify", "--pub", pub.toString(), "--sig", envFile.toString(), "--in",
              payload.toString()},
          store, FIXED_CLOCK));

      // Empty file round-trip
      Path emptySig = tempDir.resolve(algo.id() + ".empty.sig.json");
      signer.sign(emptyFile, priv, pub, pass, algo).writeToFile(emptySig);
      assertTrue(signer.verify(emptyFile, emptySig, pub).valid());

      // Flipped payload byte must fail verification (CLI exit 1)
      Path modified = tempDir.resolve(algo.id() + ".modified.bin");
      Files.writeString(modified, "Fictional confidential manifesX\n", StandardCharsets.UTF_8);
      assertFalse(signer.verify(modified, envFile, pub).valid());
      assertEquals(1, Main.run(
          new String[] {"verify", "--pub", pub.toString(), "--sig", envFile.toString(), "--in",
              modified.toString()},
          store, FIXED_CLOCK));

      // Flipped JSON signature byte must fail
      SignatureEnvelope badSig =
          new SignatureEnvelope(
              env.algo(), env.digest(), env.timestamp(), env.keyFingerprint(),
              flipFirstChar(env.signature()));
      Path badSigFile = tempDir.resolve(algo.id() + ".bad.sig.json");
      badSig.writeToFile(badSigFile);
      assertFalse(signer.verify(payload, badSigFile, pub).valid());

      // Wrong public key fails
      Path otherPriv = tempDir.resolve(algo.id() + ".other.key.pem");
      Path otherPub = tempDir.resolve(algo.id() + ".other.pub.pem");
      store.saveKeyPair(store.generateKeyPair(algo), otherPriv, otherPub, "other".toCharArray());
      assertFalse(signer.verify(payload, envFile, otherPub).valid());

      // Wrong passphrase rejected cleanly
      assertThrows(
          SigToolException.class,
          () -> store.loadPrivateKey(priv, "wrong-pass".toCharArray(), algo));
    }
  }

  @Test
  void streaming100MbEcdsaUsesBoundedMemoryAndEd25519RejectsOversized(@TempDir Path tempDir)
      throws IOException {
    PemKeyStore store = new PemKeyStore(10_000);
    FileSigner signer = new FileSigner(store, FIXED_CLOCK);

    Path bigFile = tempDir.resolve("hundred_mb.bin");
    byte[] block = new byte[1024 * 1024];
    for (int i = 0; i < block.length; i++) {
      block[i] = (byte) (i & 0xFF);
    }
    try (OutputStream out = Files.newOutputStream(bigFile)) {
      for (int mb = 0; mb < 100; mb++) {
        out.write(block);
      }
    }

    Path priv = tempDir.resolve("stream.key.pem");
    Path pub = tempDir.resolve("stream.pub.pem");
    char[] pass = "stream-pass".toCharArray();
    store.saveKeyPair(store.generateKeyPair(SignatureAlgorithm.ECDSA_P256), priv, pub, pass);

    Runtime rt = Runtime.getRuntime();
    System.gc();
    long heapBefore = rt.totalMemory() - rt.freeMemory();
    SignatureEnvelope env = signer.sign(bigFile, priv, pub, pass, SignatureAlgorithm.ECDSA_P256);
    Path envFile = tempDir.resolve("big.sig.json");
    env.writeToFile(envFile);
    assertTrue(signer.verify(bigFile, envFile, pub).valid());
    long heapAfter = rt.totalMemory() - rt.freeMemory();
    assertTrue(
        heapAfter - heapBefore < 48L * 1024L * 1024L,
        "Streaming sign/verify should not retain whole 100MB payload in heap");

    // Ed25519 enforces documented 64 MiB safety limit
    Path edPriv = tempDir.resolve("ed.key.pem");
    Path edPub = tempDir.resolve("ed.pub.pem");
    store.saveKeyPair(store.generateKeyPair(SignatureAlgorithm.ED25519), edPriv, edPub, pass);
    assertThrows(
        SigToolException.class,
        () -> signer.sign(bigFile, edPriv, edPub, pass, SignatureAlgorithm.ED25519));
  }

  @Test
  void signaturePadTrimAlphaPngSvgAndImageStamp(@TempDir Path tempDir) throws IOException {
    SignaturePadModel model = new SignaturePadModel();
    model.addStroke(
        new SignaturePadModel.Stroke(
            List.of(
                new SignaturePadModel.StrokePoint(50, 60, 100),
                new SignaturePadModel.StrokePoint(120, 40, 115),
                new SignaturePadModel.StrokePoint(190, 80, 140)),
            new Color(10, 20, 80),
            4.5));

    BufferedImage canvas = model.renderTransparent(400, 200);
    BufferedImage trimmed = SignaturePadModel.trimTransparent(canvas, 2);
    assertTrue(trimmed.getWidth() < 400);
    assertTrue(trimmed.getHeight() < 200);

    Path pngOut = tempDir.resolve("trimmed.png");
    SignaturePadModel.exportPng(trimmed, pngOut);
    BufferedImage reloaded = ImageIO.read(pngOut.toFile());
    // Top-left padded corner remains transparent (alpha == 0)
    int cornerAlpha = (reloaded.getRGB(0, 0) >>> 24) & 0xFF;
    assertEquals(0, cornerAlpha);

    Path svgOut = tempDir.resolve("sig.svg");
    model.exportSvg(400, 200, svgOut);
    String svg = Files.readString(svgOut, StandardCharsets.UTF_8);
    assertTrue(svg.contains("<svg") && svg.contains("<path d=\"M"));

    BufferedImage baseDoc = new BufferedImage(300, 200, BufferedImage.TYPE_INT_ARGB);
    BufferedImage stamped =
        SignaturePadModel.stampSignature(baseDoc, reloaded, 0.25, 0.25, 0.50);
    assertTrue(SignaturePadModel.computeTightBounds(stamped, 0) != null);
  }

  @Test
  void swingSignaturePadSmokeTest() throws Exception {
    Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
    SwingUtilities.invokeAndWait(
        () -> {
          SignaturePadFrame frame = new SignaturePadFrame();
          frame.setVisible(true);
          frame.dispose();
        });
  }

  private static String flipFirstChar(String b64) {
    char replacement = b64.charAt(0) == 'A' ? 'B' : 'A';
    return replacement + b64.substring(1);
  }
}
