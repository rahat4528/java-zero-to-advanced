package dev.javaprojects.zipper;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.List;
import java.util.Random;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ZipperTest {
  @Test
  void roundTripBinaryEmptyUtf8TenMegabyteFolderAndPreserveMtime(@TempDir Path dir)
      throws IOException {
    Path src = dir.resolve("src");
    Path emptyDir = src.resolve("empty_folder");
    Path subDir = src.resolve("nested");
    Files.createDirectories(emptyDir);
    Files.createDirectories(subDir);

    byte[] binary = new byte[4096];
    new Random(42L).nextBytes(binary);
    Path binFile = src.resolve("random.bin");
    Files.write(binFile, binary);

    Path emptyFile = src.resolve("empty.txt");
    Files.writeString(emptyFile, "", StandardCharsets.UTF_8);

    Path utf8File = subDir.resolve("café-résumé.txt");
    Files.writeString(utf8File, "Hello Unicode World αβγ", StandardCharsets.UTF_8);

    byte[] tenMb = new byte[10 * 1024 * 1024];
    new Random(99L).nextBytes(tenMb);
    Path largeFile = src.resolve("big_10mb.dat");
    Files.write(largeFile, tenMb);

    FileTime fixedTime = FileTime.from(Instant.parse("2025-05-01T12:30:00Z"));
    Files.setLastModifiedTime(utf8File, fixedTime);

    Path zipPath = dir.resolve("bundle.zip");
    int count = ArchiveWriter.create(zipPath, List.of(src), 6, false, ProgressReporter.noop());
    assertTrue(count >= 6);

    List<ArchiveEntryInfo> listed = ArchiveReader.list(zipPath);
    assertTrue(listed.stream().anyMatch(e -> e.name().equals("src/empty_folder/") && e.directory()));
    assertTrue(listed.stream().anyMatch(e -> e.name().equals("src/nested/café-résumé.txt")));

    Path dest = dir.resolve("out");
    ArchiveReader.extract(zipPath, dest, false, ProgressReporter.noop());

    assertTrue(Files.isDirectory(dest.resolve("src/empty_folder")));
    assertArrayEquals(binary, Files.readAllBytes(dest.resolve("src/random.bin")));
    assertEquals("", Files.readString(dest.resolve("src/empty.txt"), StandardCharsets.UTF_8));
    assertEquals(
        "Hello Unicode World αβγ",
        Files.readString(dest.resolve("src/nested/café-résumé.txt"), StandardCharsets.UTF_8));
    assertArrayEquals(tenMb, Files.readAllBytes(dest.resolve("src/big_10mb.dat")));

    long deltaMs =
        Math.abs(
            Files.getLastModifiedTime(dest.resolve("src/nested/café-résumé.txt")).toMillis()
                - fixedTime.toMillis());
    assertTrue(deltaMs <= 2000L, "ZIP DOS timestamp precision within 2 seconds: " + deltaMs);
  }

  @Test
  void testFailsWithCrcErrorOnFlippedByte(@TempDir Path dir) throws IOException {
    byte[] payload = new byte[2048];
    new Random(123L).nextBytes(payload);
    Path file = dir.resolve("data.bin");
    Files.write(file, payload);
    Path zip = dir.resolve("corrupt.zip");
    ArchiveWriter.create(zip, List.of(file), 6, false, ProgressReporter.noop());

    ArchiveReader.IntegrityReport ok = ArchiveReader.test(zip, ProgressReporter.noop());
    assertEquals(1, ok.entryCount());

    byte[] bytes = Files.readAllBytes(zip);
    int targetOffset = Math.min(bytes.length - 1, 100);
    bytes[targetOffset] ^= (byte) 0x55;
    Files.write(zip, bytes);

    assertThrows(ZipperException.class, () -> ArchiveReader.test(zip, ProgressReporter.noop()));
  }

  @Test
  void rejectsZipSlipEntriesAndExistingOverwriteWithoutForce(@TempDir Path dir)
      throws IOException {
    List<String> malicious =
        List.of("../evil.txt", "safe/../../evil.txt", "/etc/passwd", "C:\\Windows\\evil.txt");
    for (int i = 0; i < malicious.size(); i++) {
      Path malZip = dir.resolve("mal-" + i + ".zip");
      try (ZipOutputStream zos =
          new ZipOutputStream(Files.newOutputStream(malZip), StandardCharsets.UTF_8)) {
        zos.putNextEntry(new ZipEntry(malicious.get(i)));
        zos.write("bad".getBytes(StandardCharsets.UTF_8));
        zos.closeEntry();
      }
      Path extractDir = dir.resolve("extract-" + i);
      assertThrows(
          ZipperException.class,
          () -> ArchiveReader.extract(malZip, extractDir, false, ProgressReporter.noop()),
          "Should reject zip-slip: " + malicious.get(i));
    }

    Path safeFile = dir.resolve("hello.txt");
    Files.writeString(safeFile, "new content", StandardCharsets.UTF_8);
    Path zip = dir.resolve("safe.zip");
    ArchiveWriter.create(zip, List.of(safeFile), 9, false, ProgressReporter.noop());

    Path targetDir = dir.resolve("target");
    Files.createDirectories(targetDir);
    Path existing = targetDir.resolve("hello.txt");
    Files.writeString(existing, "existing", StandardCharsets.UTF_8);

    assertThrows(
        ZipperException.class,
        () -> ArchiveReader.extract(zip, targetDir, false, ProgressReporter.noop()));
    assertEquals("existing", Files.readString(existing, StandardCharsets.UTF_8));

    ArchiveReader.extract(zip, targetDir, true, ProgressReporter.noop());
    assertEquals("new content", Files.readString(existing, StandardCharsets.UTF_8));
  }

  @Test
  void validatesMissingInputsCompressionLevelsAndCliParsing(@TempDir Path dir)
      throws IOException {
    Path missing = dir.resolve("does-not-exist.txt");
    Path outZip = dir.resolve("out.zip");
    assertThrows(
        ZipperException.class,
        () -> ArchiveWriter.create(outZip, List.of(missing), 6, false, ProgressReporter.noop()));

    Path sample = dir.resolve("sample.txt");
    Files.writeString(sample, "Compression level check ".repeat(20), StandardCharsets.UTF_8);

    Path storedZip = dir.resolve("level0.zip");
    Path maxZip = dir.resolve("level9.zip");
    ArchiveWriter.create(storedZip, List.of(sample), 0, false, ProgressReporter.noop());
    ArchiveWriter.create(maxZip, List.of(sample), 9, false, ProgressReporter.noop());

    assertEquals(1, ArchiveReader.test(storedZip, ProgressReporter.noop()).entryCount());
    assertEquals(1, ArchiveReader.test(maxZip, ProgressReporter.noop()).entryCount());
    assertTrue(Files.size(maxZip) < Files.size(storedZip));

    assertThrows(
        ZipperException.class,
        () -> ArchiveWriter.create(storedZip, List.of(sample), 6, false, ProgressReporter.noop()));
    assertThrows(
        ZipperException.class,
        () -> ArchiveWriter.create(dir.resolve("bad.zip"), List.of(sample), 10, false, null));

    CliParser.Command createCmd =
        CliParser.parse(new String[] {"create", "a.zip", "dir1", "f.txt", "-l", "9", "--force"});
    assertTrue(createCmd instanceof CliParser.CreateCommand);
    CliParser.CreateCommand cc = (CliParser.CreateCommand) createCmd;
    assertEquals(9, cc.level());
    assertTrue(cc.force());
    assertEquals(2, cc.inputs().size());

    CliParser.Command extractCmd =
        CliParser.parse(new String[] {"zipper", "extract", "a.zip", "-o", "dest"});
    assertTrue(extractCmd instanceof CliParser.ExtractCommand);
    assertThrows(ZipperException.class, () -> CliParser.parse(new String[] {"unknown"}));

    // Exercise console progress reporter cleanly against a discard stream
    ProgressReporter bar =
        ProgressReporter.console(
            new PrintStream(OutputStream.nullOutputStream(), false, StandardCharsets.UTF_8));
    bar.onProgress("sample.txt", 50, 100);
    bar.onProgress("sample.txt", 100, 100);
  }
}
