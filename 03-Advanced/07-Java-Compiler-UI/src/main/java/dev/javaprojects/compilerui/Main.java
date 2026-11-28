package dev.javaprojects.compilerui;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import javax.swing.SwingUtilities;

/** Entry point supporting Swing IDE compiler UI, CLI compile/lex modes, and {@code --demo}. */
public final class Main {
  private Main() {}

  /** CLI and Swing application entry point. */
  public static void main(String[] args) {
    try {
      run(args);
    } catch (CompilerException ex) {
      System.err.println("Error: " + ex.getMessage());
      System.exit(2);
    }
  }

  static void run(String[] args) {
    Path openFile = null;
    for (int i = 0; i < args.length; i++) {
      switch (args[i]) {
        case "--help", "-h" -> {
          printUsage();
          return;
        }
        case "--demo" -> {
          runDemo();
          return;
        }
        case "--lex" -> {
          if (i + 1 >= args.length) {
            throw new CompilerException("Missing source file path after --lex");
          }
          runLex(Path.of(args[++i]));
          return;
        }
        case "--compile" -> {
          if (i + 1 >= args.length) {
            throw new CompilerException("Missing source file path after --compile");
          }
          runCompile(Path.of(args[++i]));
          return;
        }
        default -> {
          if (args[i].startsWith("-")) {
            throw new CompilerException("Unknown option: " + args[i]);
          }
          openFile = Path.of(args[i]);
        }
      }
    }
    final Path target = openFile;
    SwingUtilities.invokeLater(() -> new CompilerFrame(target).setVisible(true));
  }

  private static void runLex(Path file) {
    try {
      String text = Files.readString(file, StandardCharsets.UTF_8);
      List<JavaLexer.Token> tokens = JavaLexer.tokenize(text);
      for (JavaLexer.Token token : tokens) {
        System.out.println(
            token.type() + " [" + token.line() + ":" + token.column() + "] " + token.lexeme());
      }
    } catch (IOException ex) {
      throw new CompilerException("Cannot read file for --lex: " + file, ex);
    }
  }

  private static void runCompile(Path file) {
    try {
      Path tempOut = Files.createTempDirectory("compilerui-cli-");
      try {
        CompilerService service = new CompilerService();
        CompilerService.CompileResult res =
            service.compile(List.of(file), CompileFlagPreset.defaultJava21(), tempOut);
        for (DiagnosticItem item : res.diagnostics()) {
          System.out.println(item.formatShort());
        }
        if (!res.success()) {
          throw new CompilerException("Compilation failed with diagnostics.");
        }
      } finally {
        deleteTree(tempOut);
      }
    } catch (IOException ex) {
      throw new CompilerException("Failed preparing temporary output directory", ex);
    }
  }

  private static void runDemo() {
    Path tempRoot = null;
    try {
      tempRoot = Files.createTempDirectory("compiler ui demo ");
      Path spacedSrc = tempRoot.resolve("my space src");
      Path outDir = tempRoot.resolve("out classes");
      Files.createDirectories(spacedSrc);

      Path validFile = spacedSrc.resolve("Greeter.java");
      Files.writeString(
          validFile,
          """
          package demo.app;

          public class Greeter {
            public static void main(String[] args) {
              String text = \"\"\"
                  // inside text block
                  Hello Compiler UI!
                  \"\"\";
              System.out.println(text.trim());
            }
          }
          """,
          StandardCharsets.UTF_8);

      CompilerService compiler = new CompilerService();
      List<MainClassFinder.MainEntry> mains = MainClassFinder.findMainClasses(List.of(validFile));
      CompilerService.CompileResult compileOk =
          compiler.compile(List.of(validFile), CompileFlagPreset.defaultJava21(), outDir);
      ProcessRunner runner = new ProcessRunner();
      ProcessRunner.RunResult runOk =
          runner.run(
              spacedSrc,
              outDir,
              mains.get(0).binaryClassName(),
              CompileFlagPreset.defaultJava21(),
              Duration.ofSeconds(10),
              "",
              (kind, chunk) -> {});

      Path brokenFile = spacedSrc.resolve("Broken.java");
      Files.writeString(
          brokenFile,
          "public class Broken { public static void main(String[] args) { int x = \"bad\"; } }\n",
          StandardCharsets.UTF_8);
      CompilerService.CompileResult compileFail =
          compiler.compile(List.of(brokenFile), CompileFlagPreset.defaultJava21(), outDir);

      Path loopFile = spacedSrc.resolve("InfiniteLoop.java");
      Files.writeString(
          loopFile,
          "public class InfiniteLoop { public static void main(String[] a) throws Exception {"
              + " while (true) { Thread.sleep(50); } } }\n",
          StandardCharsets.UTF_8);
      CompilerService.CompileResult loopOk =
          compiler.compile(List.of(loopFile), CompileFlagPreset.defaultJava21(), outDir);
      ProcessRunner.RunResult loopTimedOut =
          runner.run(
              spacedSrc,
              outDir,
              "InfiniteLoop",
              CompileFlagPreset.defaultJava21(),
              Duration.ofMillis(400),
              "",
              (kind, chunk) -> {});

      System.out.println(
          "MainFound="
              + mains.get(0).binaryClassName()
              + " SpacedCompileSuccess="
              + compileOk.success()
              + " RunExit="
              + runOk.exitCode()
              + " DiagnosticsOnBroken="
              + compileFail.diagnostics().size()
              + " LoopCompiled="
              + loopOk.success()
              + " TimeoutKilled="
              + loopTimedOut.timedOut());
    } catch (IOException ex) {
      throw new CompilerException("Demo execution failed", ex);
    } finally {
      if (tempRoot != null) {
        deleteTree(tempRoot);
      }
    }
  }

  private static void deleteTree(Path root) {
    if (root == null || !Files.exists(root)) {
      return;
    }
    try (Stream<Path> walk = Files.walk(root)) {
      walk.sorted(Comparator.reverseOrder())
          .forEach(
              path -> {
                try {
                  Files.deleteIfExists(path);
                } catch (IOException ignored) {
                  // Best-effort temp cleanup.
                }
              });
    } catch (IOException ignored) {
      // Best-effort temp cleanup.
    }
  }

  private static void printUsage() {
    System.out.println(
        """
        Usage: java -jar java-compiler-ui-1.0.0.jar [options] [file.java]
          --demo              Run programmatic compiler, spaced-path run, and timeout kill demo
          --compile <file>    Compile a Java file and print structured diagnostics
          --lex <file>        Tokenize a Java file with the Java 21 lexer
          -h, --help          Show this help text
        """);
  }
}
