package dev.javaprojects.compilerui;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.StandardLocation;
import javax.tools.ToolProvider;

/** Compiles Java sources via {@code javax.tools.JavaCompiler} or external CLI {@code javac}. */
public final class CompilerService {

  /** Immutable compilation outcome including diagnostics and output class directory. */
  public record CompileResult(
      boolean success,
      List<DiagnosticItem> diagnostics,
      String rawOutput,
      Path outputDir) {}

  /** Compiles source files using the in-process JDK {@link JavaCompiler}. */
  public CompileResult compile(
      List<Path> sourceFiles, CompileFlagPreset preset, Path outputDir) {
    Objects.requireNonNull(sourceFiles, "sourceFiles");
    Objects.requireNonNull(preset, "preset");
    Objects.requireNonNull(outputDir, "outputDir");
    if (sourceFiles.isEmpty()) {
      throw new CompilerException("No Java source files provided for compilation.");
    }
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    if (compiler == null) {
      throw new CompilerException(
          "No JDK JavaCompiler found (ToolProvider.getSystemJavaCompiler() returned null). "
              + "Install/run JDK 21+ or use CLI javac fallback.");
    }

    try {
      Files.createDirectories(outputDir);
    } catch (IOException ex) {
      throw new CompilerException("Cannot create compiler output directory: " + outputDir, ex);
    }

    DiagnosticCollector<JavaFileObject> collector = new DiagnosticCollector<>();
    try (StandardJavaFileManager fileManager =
        compiler.getStandardFileManager(collector, Locale.ROOT, StandardCharsets.UTF_8)) {
      fileManager.setLocationFromPaths(StandardLocation.CLASS_OUTPUT, List.of(outputDir));
      Iterable<? extends JavaFileObject> units = fileManager.getJavaFileObjectsFromPaths(sourceFiles);

      List<String> options = new ArrayList<>();
      options.add("--release");
      options.add(preset.releaseVersion());
      if (preset.lintAll()) {
        options.add("-Xlint:all");
      }
      if (preset.debugInfo()) {
        options.add("-g");
      }
      if (preset.enablePreview()) {
        options.add("--enable-preview");
      }

      boolean ok =
          Boolean.TRUE.equals(
              compiler.getTask(null, fileManager, collector, options, null, units).call());

      List<DiagnosticItem> items = new ArrayList<>();
      StringBuilder raw = new StringBuilder();
      for (Diagnostic<? extends JavaFileObject> diag : collector.getDiagnostics()) {
        Path path =
            diag.getSource() != null ? Path.of(diag.getSource().toUri()) : null;
        DiagnosticItem item =
            new DiagnosticItem(
                DiagnosticItem.fromKind(diag.getKind()),
                path,
                diag.getLineNumber(),
                diag.getColumnNumber(),
                diag.getCode() == null ? "javac" : diag.getCode(),
                diag.getMessage(Locale.ROOT));
        items.add(item);
        raw.append(item.formatShort()).append(System.lineSeparator());
      }
      return new CompileResult(ok, List.copyOf(items), raw.toString(), outputDir);
    } catch (IOException ex) {
      throw new CompilerException("Programmatic compilation failed", ex);
    }
  }

  /** Fallback compiler invocation running external {@code javac} executable via ProcessBuilder. */
  public CompileResult compileWithCliJavac(
      Path javacBinary, List<Path> sourceFiles, CompileFlagPreset preset, Path outputDir) {
    Objects.requireNonNull(javacBinary, "javacBinary");
    Objects.requireNonNull(sourceFiles, "sourceFiles");
    Objects.requireNonNull(preset, "preset");
    Objects.requireNonNull(outputDir, "outputDir");
    if (sourceFiles.isEmpty()) {
      throw new CompilerException("No Java source files provided for CLI javac.");
    }
    try {
      Files.createDirectories(outputDir);
    } catch (IOException ex) {
      throw new CompilerException("Cannot create compiler output directory: " + outputDir, ex);
    }

    List<String> cmd = new ArrayList<>();
    cmd.add(javacBinary.toString());
    cmd.add("-encoding");
    cmd.add("UTF-8");
    cmd.addAll(preset.toCompilerArgs(outputDir));
    for (Path source : sourceFiles) {
      cmd.add(source.toAbsolutePath().toString());
    }

    try {
      ProcessBuilder pb = new ProcessBuilder(cmd);
      pb.redirectErrorStream(true);
      Process proc = pb.start();
      String output;
      try (var in = proc.getInputStream()) {
        output = new String(in.readAllBytes(), StandardCharsets.UTF_8);
      }
      int code = proc.waitFor();
      List<DiagnosticItem> parsed = JavacOutputParser.parse(output);
      return new CompileResult(code == 0, parsed, output, outputDir);
    } catch (IOException ex) {
      throw new CompilerException("Failed executing CLI javac: " + javacBinary, ex);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new CompilerException("Interrupted waiting for CLI javac", ex);
    }
  }

  /** Resolves sibling {@code javac} binary next to the active JVM executable. */
  public static Path detectSiblingJavac() {
    String javaHome = System.getProperty("java.home");
    if (javaHome == null || javaHome.isBlank()) {
      return Path.of("javac");
    }
    Path binDir = Path.of(javaHome, "bin");
    Path exe = binDir.resolve("javac.exe");
    if (Files.isExecutable(exe)) {
      return exe;
    }
    Path unix = binDir.resolve("javac");
    return Files.isExecutable(unix) ? unix : Path.of("javac");
  }
}
