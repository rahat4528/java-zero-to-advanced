package dev.javaprojects.ideplugin.host;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.javaprojects.ideplugin.api.EditorEvent;
import dev.javaprojects.ideplugin.api.EditorPlugin;
import dev.javaprojects.ideplugin.api.HostApi;
import java.awt.GraphicsEnvironment;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import javax.swing.SwingUtilities;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PluginHostTest {
  private static final class MemoryBuffer implements HostApiImpl.EditorBuffer {
    final StringBuilder text = new StringBuilder();
    int lastJumpLine = -1;

    @Override
    public String getText() {
      return text.toString();
    }

    @Override
    public void replaceRange(int start, int end, String replacement) {
      text.replace(start, end, replacement);
    }

    @Override
    public void jumpToLine(int oneBasedLine) {
      lastJumpLine = oneBasedLine;
    }
  }

  private static Path buildSyntheticPluginJar(
      Path workDir,
      String jarName,
      String manifestJson,
      String spiServiceClass,
      String pkg,
      String simpleClassName,
      String javaSource)
      throws Exception {
    Path srcDir = workDir.resolve("src_" + jarName.replace(".jar", ""));
    Path classesDir = workDir.resolve("cls_" + jarName.replace(".jar", ""));
    Files.createDirectories(classesDir);

    if (javaSource != null && simpleClassName != null) {
      Path javaFile =
          srcDir.resolve(pkg.replace('.', '/')).resolve(simpleClassName + ".java");
      Files.createDirectories(javaFile.getParent());
      Files.writeString(javaFile, javaSource, StandardCharsets.UTF_8);

      JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
      String apiCp = HostApi.class.getProtectionDomain().getCodeSource().getLocation().toURI().getPath();
      if (apiCp.startsWith("/") && apiCp.length() > 2 && apiCp.charAt(2) == ':') {
        apiCp = apiCp.substring(1);
      }
      int rc =
          compiler.run(
              null,
              null,
              new ByteArrayOutputStream(),
              "--release",
              "21",
              "-cp",
              apiCp,
              "-d",
              classesDir.toString(),
              javaFile.toString());
      assertEquals(0, rc, "Synthetic test plugin failed to compile: " + simpleClassName);
    }

    Path jarPath = workDir.resolve(jarName);
    try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(jarPath))) {
      if (manifestJson != null) {
        jos.putNextEntry(new JarEntry("plugin.json"));
        jos.write(manifestJson.getBytes(StandardCharsets.UTF_8));
        jos.closeEntry();
      }
      if (spiServiceClass != null) {
        jos.putNextEntry(new JarEntry("META-INF/services/" + EditorPlugin.class.getName()));
        jos.write((spiServiceClass + "\n").getBytes(StandardCharsets.UTF_8));
        jos.closeEntry();
      }
      if (Files.isDirectory(classesDir)) {
        try (var walk = Files.walk(classesDir)) {
          for (Path cls : walk.filter(Files::isRegularFile).toList()) {
            String rel = classesDir.relativize(cls).toString().replace('\\', '/');
            jos.putNextEntry(new JarEntry(rel));
            jos.write(Files.readAllBytes(cls));
            jos.closeEntry();
          }
        }
      }
    }
    return jarPath;
  }

  @Test
  void invalidManifestsMissingServiceAndMaliciousExceptionsAreContained(@TempDir Path tempDir)
      throws Exception {
    Path pluginsDir = Files.createDirectories(tempDir.resolve("jars"));
    Path buildTmp = Files.createDirectories(tempDir.resolve("buildtmp"));

    // 1. Wrong API version
    buildSyntheticPluginJar(
        buildTmp,
        "wrong-api.jar",
        """
        {"id":"bad-api","name":"BadApi","version":"1.0","min_host_version":1,"api_version":99,"permissions":[]}
        """,
        null,
        null,
        null,
        null);
    Files.move(buildTmp.resolve("wrong-api.jar"), pluginsDir.resolve("wrong-api.jar"));

    // 2. Missing plugin.json
    buildSyntheticPluginJar(buildTmp, "no-manifest.jar", null, null, null, null, null);
    Files.move(buildTmp.resolve("no-manifest.jar"), pluginsDir.resolve("no-manifest.jar"));

    // 3. Malformed plugin.json
    buildSyntheticPluginJar(buildTmp, "malformed.jar", "{not json", null, null, null, null);
    Files.move(buildTmp.resolve("malformed.jar"), pluginsDir.resolve("malformed.jar"));

    // 4. Valid manifest but missing ServiceLoader entry
    buildSyntheticPluginJar(
        buildTmp,
        "no-spi.jar",
        """
        {"id":"no-spi","name":"NoSpi","version":"1.0","min_host_version":1,"api_version":1,"permissions":[]}
        """,
        null,
        null,
        null,
        null);
    Files.move(buildTmp.resolve("no-spi.jar"), pluginsDir.resolve("no-spi.jar"));

    // 5. Plugin throwing RuntimeException inside registered command AND LinkageError cleanly caught
    String throwCmdSrc =
        """
        package dev.testplugin;
        import dev.javaprojects.ideplugin.api.*;
        public class ThrowCmdPlugin implements EditorPlugin {
          public String id() { return "throw-cmd"; }
          public void activate(HostApi host) {
            host.registerCommand("boom.cmd", "Boom", () -> { throw new LinkageError("bad link"); });
          }
          public void deactivate() {}
        }
        """;
    buildSyntheticPluginJar(
        buildTmp,
        "throw-cmd.jar",
        """
        {"id":"throw-cmd","name":"ThrowCmd","version":"1.0","min_host_version":1,"api_version":1,"permissions":[]}
        """,
        "dev.testplugin.ThrowCmdPlugin",
        "dev.testplugin",
        "ThrowCmdPlugin",
        throwCmdSrc);
    Files.move(buildTmp.resolve("throw-cmd.jar"), pluginsDir.resolve("throw-cmd.jar"));

    // 6. Duplicate command id collision
    String dupSrcA =
        """
        package dev.testplugin;
        import dev.javaprojects.ideplugin.api.*;
        public class DupA implements EditorPlugin {
          public String id() { return "dup-a"; }
          public void activate(HostApi host) { host.registerCommand("shared.cmd", "First", () -> {}); }
          public void deactivate() {}
        }
        """;
    String dupSrcB =
        """
        package dev.testplugin;
        import dev.javaprojects.ideplugin.api.*;
        public class DupB implements EditorPlugin {
          public String id() { return "dup-b"; }
          public void activate(HostApi host) { host.registerCommand("shared.cmd", "Second", () -> {}); }
          public void deactivate() {}
        }
        """;
    buildSyntheticPluginJar(
        buildTmp,
        "dup-a.jar",
        """
        {"id":"dup-a","name":"DupA","version":"1.0","min_host_version":1,"api_version":1,"permissions":[]}
        """,
        "dev.testplugin.DupA",
        "dev.testplugin",
        "DupA",
        dupSrcA);
    buildSyntheticPluginJar(
        buildTmp,
        "dup-b.jar",
        """
        {"id":"dup-b","name":"DupB","version":"1.0","min_host_version":1,"api_version":1,"permissions":[]}
        """,
        "dev.testplugin.DupB",
        "dev.testplugin",
        "DupB",
        dupSrcB);
    Files.move(buildTmp.resolve("dup-a.jar"), pluginsDir.resolve("01-dup-a.jar"));
    Files.move(buildTmp.resolve("dup-b.jar"), pluginsDir.resolve("02-dup-b.jar"));

    MemoryBuffer buf = new MemoryBuffer();
    CommandRegistry registry = new CommandRegistry();
    List<String> logs = new ArrayList<>();
    PluginManager mgr =
        new PluginManager(buf, registry, logs::add, (t, b) -> {}, null);

    PluginManager.LoadReport report = mgr.loadDirectory(pluginsDir);
    assertEquals(List.of("dup-a", "throw-cmd"), report.loadedIds());
    assertTrue(report.rejectedFiles().containsKey("wrong-api.jar"));
    assertTrue(report.rejectedFiles().containsKey("no-manifest.jar"));
    assertTrue(report.rejectedFiles().containsKey("malformed.jar"));
    assertTrue(report.rejectedFiles().containsKey("no-spi.jar"));
    assertTrue(report.rejectedFiles().containsKey("02-dup-b.jar"));

    // Command throwing LinkageError does not crash host
    registry.executeSafely("boom.cmd", logs::add);
    assertTrue(logs.stream().anyMatch(l -> l.contains("bad link")));
    mgr.unloadAll();
  }

  @Test
  void loadUnloadHundredTimesClosesEveryPluginClassLoader(@TempDir Path tempDir)
      throws Exception {
    String cleanSrc =
        """
        package dev.testplugin;
        import dev.javaprojects.ideplugin.api.*;
        public class CyclePlugin implements EditorPlugin {
          public String id() { return "cycle"; }
          public void activate(HostApi host) {
            host.registerCommand("cycle.ping", "Ping", () -> host.log("pong"));
            host.subscribe(ev -> host.log("ev=" + ev.type()));
          }
          public void deactivate() {}
        }
        """;
    Path jar =
        buildSyntheticPluginJar(
            tempDir,
            "cycle.jar",
            """
            {"id":"cycle","name":"Cycle","version":"1.0","min_host_version":1,"api_version":1,"permissions":[]}
            """,
            "dev.testplugin.CyclePlugin",
            "dev.testplugin",
            "CyclePlugin",
            cleanSrc);

    MemoryBuffer buf = new MemoryBuffer();
    CommandRegistry registry = new CommandRegistry();
    AtomicInteger closeHookCount = new AtomicInteger();
    PluginManager mgr =
        new PluginManager(
            buf,
            registry,
            ignored -> {},
            (t, b) -> {},
            id -> closeHookCount.incrementAndGet());

    for (int round = 0; round < 100; round++) {
      assertEquals("cycle", mgr.loadSingleJar(jar));
      registry.publishEvent(new EditorEvent(EditorEvent.Type.TEXT_CHANGED, 1, "edit"), s -> {});
      assertEquals(1, registry.listCommands().size());
      assertTrue(mgr.unload("cycle"));
      assertTrue(registry.listCommands().isEmpty());
    }
    assertEquals(100, closeHookCount.get());
  }

  @Test
  void realBundledSamplePluginJarsExecuteAgainstBufferCleanly(@TempDir Path tempDir)
      throws Exception {
    Path stage = Files.createDirectories(tempDir.resolve("stage"));
    List<Path> pluginTargets =
        List.of(
            Path.of("../plugins/word-count/target/word-count-plugin-1.0.0.jar"),
            Path.of("../plugins/todo-finder/target/todo-finder-plugin-1.0.0.jar"),
            Path.of("../plugins/trim-whitespace/target/trim-whitespace-plugin-1.0.0.jar"));
    for (Path p : pluginTargets) {
      Assumptions.assumeTrue(Files.isRegularFile(p), "Built sibling plugin JAR required: " + p);
      Files.copy(p, stage.resolve(p.getFileName()));
    }

    MemoryBuffer buffer = new MemoryBuffer();
    buffer.text.append("int x = 1;   \n// TODO: refactor parser   \n// FIXME: edge case");
    CommandRegistry registry = new CommandRegistry();
    Map<String, String> dialogs = new LinkedHashMap<>();
    AtomicInteger closedCount = new AtomicInteger();

    PluginManager mgr =
        new PluginManager(
            buffer,
            registry,
            ignored -> {},
            dialogs::put,
            id -> closedCount.incrementAndGet());
    PluginManager.LoadReport report = mgr.loadDirectory(stage);
    assertEquals(3, report.loadedIds().size());
    assertTrue(report.rejectedFiles().isEmpty());

    registry.executeSafely("word-count.show", s -> {});
    registry.executeSafely("todo-finder.scan", s -> {});
    registry.executeSafely("trim-whitespace.run", s -> {});

    assertTrue(dialogs.get("Word Count").contains("Lines: 3"));
    assertEquals(2, buffer.lastJumpLine);
    assertTrue(dialogs.containsKey("TODO / FIXME Matches (2)"));
    assertEquals("int x = 1;\n// TODO: refactor parser\n// FIXME: edge case\n", buffer.getText());

    mgr.unloadAll();
    assertEquals(3, closedCount.get());
  }

  @Test
  void swingHostFrameMountsAndDisposesOnEdt(@TempDir Path tempDir) throws Exception {
    Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Requires display");
    AtomicReference<HostFrame> ref = new AtomicReference<>();
    SwingUtilities.invokeAndWait(
        () -> {
          HostFrame frame = new HostFrame(tempDir);
          ref.set(frame);
          assertEquals(0, frame.loadedPluginCount());
          frame.dispose();
        });
    assertFalse(ref.get().isDisplayable());
  }
}
