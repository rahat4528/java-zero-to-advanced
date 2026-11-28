package dev.javaprojects.codingplatform;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.StandardLocation;
import javax.tools.ToolProvider;

/** Code execution sandbox abstraction with bounded local JVM runner and Docker container template. */
public interface Sandbox {

  /** Compilation result produced by a sandbox compiler pass. */
  record CompileOutcome(boolean success, String diagnostics, Path classOutputDir) {}

  /** Single test execution result produced by running compiled code against stdin. */
  record ExecutionOutcome(
      Verdict verdict, String stdout, String stderr, int exitCode, long elapsedMs) {}

  /** Resource caps enforced during a single test run. */
  record Limits(Duration timeout, int memoryMb, int maxOutputBytes) {}

  /** Compiles a Java submission file into {@code outputDir}. */
  CompileOutcome compile(Path javaSource, Path outputDir);

  /** Executes compiled {@code Solution} main class cleanly under resource {@code limits}. */
  ExecutionOutcome execute(
      Path classOutputDir, String mainClass, String stdinData, Limits limits);

  /** Local resource-bounded child JVM sandbox (NOT OS-container isolated; see SECURITY notice). */
  final class LocalProcessSandbox implements Sandbox {

    @Override
    public CompileOutcome compile(Path javaSource, Path outputDir) {
      JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
      if (compiler == null) {
        return new CompileOutcome(false, "IE: No JDK JavaCompiler available.", outputDir);
      }
      try {
        Files.createDirectories(outputDir);
        DiagnosticCollector<JavaFileObject> collector = new DiagnosticCollector<>();
        try (StandardJavaFileManager fm =
            compiler.getStandardFileManager(collector, Locale.ROOT, StandardCharsets.UTF_8)) {
          fm.setLocationFromPaths(StandardLocation.CLASS_OUTPUT, List.of(outputDir));
          Iterable<? extends JavaFileObject> units = fm.getJavaFileObjectsFromPaths(List.of(javaSource));
          boolean ok =
              Boolean.TRUE.equals(
                  compiler
                      .getTask(null, fm, collector, List.of("--release", "21"), null, units)
                      .call());
          StringBuilder sb = new StringBuilder();
          for (Diagnostic<? extends JavaFileObject> d : collector.getDiagnostics()) {
            sb.append(d.getKind())
                .append(" L")
                .append(d.getLineNumber())
                .append(": ")
                .append(d.getMessage(Locale.ROOT))
                .append('\n');
          }
          return new CompileOutcome(ok, sb.toString(), outputDir);
        }
      } catch (IOException ex) {
        return new CompileOutcome(false, "IE: Compile I/O error: " + ex.getMessage(), outputDir);
      }
    }

    @Override
    public ExecutionOutcome execute(
        Path classOutputDir, String mainClass, String stdinData, Limits limits) {
      Objects.requireNonNull(limits, "limits");
      if (!Files.isDirectory(classOutputDir)) {
        return new ExecutionOutcome(
            Verdict.IE, "", "Missing class output directory: " + classOutputDir, -1, 0L);
      }
      String javaBin =
          ProcessHandle.current()
              .info()
              .command()
              .orElseGet(() -> Path.of(System.getProperty("java.home"), "bin", "java").toString());

      ProcessBuilder pb =
          new ProcessBuilder(
              javaBin,
              "-Xmx" + Math.max(8, limits.memoryMb()) + "m",
              "-cp",
              classOutputDir.toAbsolutePath().toString(),
              mainClass);

      long startNs = System.nanoTime();
      try {
        Process proc = pb.start();
        try (OutputStream os = proc.getOutputStream()) {
          if (stdinData != null && !stdinData.isEmpty()) {
            os.write(stdinData.getBytes(StandardCharsets.UTF_8));
          }
        }

        AtomicBoolean oleFlag = new AtomicBoolean(false);
        ByteArrayOutputStream stdoutBuf = new ByteArrayOutputStream();
        ByteArrayOutputStream stderrBuf = new ByteArrayOutputStream();

        Thread outReader =
            readBounded(
                "ctp-stdout",
                proc.getInputStream(),
                stdoutBuf,
                limits.maxOutputBytes(),
                () -> {
                  oleFlag.set(true);
                  terminateTree(proc.toHandle());
                });
        Thread errReader =
            readBounded(
                "ctp-stderr",
                proc.getErrorStream(),
                stderrBuf,
                64 * 1024,
                () -> {});

        boolean finished = proc.waitFor(limits.timeout().toMillis(), TimeUnit.MILLISECONDS);
        if (!finished) {
          terminateTree(proc.toHandle());
          proc.waitFor(1500, TimeUnit.MILLISECONDS);
        }
        outReader.join(1500);
        errReader.join(1500);

        long elapsedMs = (System.nanoTime() - startNs) / 1_000_000L;
        String stdout = stdoutBuf.toString(StandardCharsets.UTF_8);
        String stderr = stderrBuf.toString(StandardCharsets.UTF_8);

        if (oleFlag.get()) {
          return new ExecutionOutcome(Verdict.OLE, stdout, stderr, -1, elapsedMs);
        }
        if (!finished) {
          return new ExecutionOutcome(Verdict.TLE, stdout, stderr, -1, elapsedMs);
        }
        int exit = proc.exitValue();
        if (stderr.contains("OutOfMemoryError") || stderr.contains("Java heap space")) {
          return new ExecutionOutcome(Verdict.MLE, stdout, stderr, exit, elapsedMs);
        }
        if (exit != 0) {
          return new ExecutionOutcome(Verdict.RE, stdout, stderr, exit, elapsedMs);
        }
        return new ExecutionOutcome(Verdict.AC, stdout, stderr, 0, elapsedMs);
      } catch (IOException ex) {
        return new ExecutionOutcome(Verdict.IE, "", "IE: " + ex.getMessage(), -1, 0L);
      } catch (InterruptedException ex) {
        Thread.currentThread().interrupt();
        return new ExecutionOutcome(Verdict.IE, "", "Interrupted", -1, 0L);
      }
    }

    private static Thread readBounded(
        String name,
        InputStream in,
        ByteArrayOutputStream dst,
        int maxBytes,
        Runnable onOverflow) {
      Thread t =
          new Thread(
              () -> {
                byte[] buf = new byte[4096];
                int total = 0;
                try (in) {
                  int n;
                  while ((n = in.read(buf)) != -1) {
                    int allowed = Math.min(n, Math.max(0, maxBytes - total));
                    if (allowed > 0) {
                      dst.write(buf, 0, allowed);
                      total += allowed;
                    }
                    if (total >= maxBytes && n > allowed) {
                      onOverflow.run();
                      break;
                    }
                  }
                } catch (IOException ignored) {
                  // Stream closes cleanly upon process kill.
                }
              },
              name);
      t.setDaemon(true);
      t.start();
      return t;
    }

    private static void terminateTree(ProcessHandle root) {
      List<ProcessHandle> desc = root.descendants().toList();
      for (int i = desc.size() - 1; i >= 0; i--) {
        if (desc.get(i).isAlive()) {
          desc.get(i).destroyForcibly();
        }
      }
      if (root.isAlive()) {
        root.destroyForcibly();
      }
    }
  }

  /** Rootless/network-disabled Docker sandbox template ({@code UNVERIFIED} if daemon stopped). */
  final class DockerSandbox implements Sandbox {
    private final String imageName;

    /** Constructs a Docker sandbox wrapping the configured JDK image tag. */
    public DockerSandbox(String imageName) {
      this.imageName = Objects.requireNonNull(imageName, "imageName");
    }

    /** Builds exact hardened container command flags isolating submission execution. */
    public List<String> buildDockerCommand(Path classOutputDir, String mainClass, Limits limits) {
      return List.of(
          "docker",
          "run",
          "--rm",
          "-i",
          "--network=none",
          "--read-only",
          "--cpus=1",
          "--memory=" + Math.max(32, limits.memoryMb()) + "m",
          "--pids-limit=64",
          "-v",
          classOutputDir.toAbsolutePath() + ":/work:ro",
          imageName,
          "java",
          "-Xmx" + Math.max(8, limits.memoryMb()) + "m",
          "-cp",
          "/work",
          mainClass);
    }

    @Override
    public CompileOutcome compile(Path javaSource, Path outputDir) {
      return new LocalProcessSandbox().compile(javaSource, outputDir);
    }

    @Override
    public ExecutionOutcome execute(
        Path classOutputDir, String mainClass, String stdinData, Limits limits) {
      ProcessBuilder pb = new ProcessBuilder(buildDockerCommand(classOutputDir, mainClass, limits));
      try {
        Process p = pb.start();
        try (OutputStream os = p.getOutputStream()) {
          if (stdinData != null) {
            os.write(stdinData.getBytes(StandardCharsets.UTF_8));
          }
        }
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String err = new String(p.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean ok = p.waitFor(limits.timeout().toMillis() + 2000L, TimeUnit.MILLISECONDS);
        if (!ok) {
          p.destroyForcibly();
          return new ExecutionOutcome(Verdict.TLE, out, err, -1, limits.timeout().toMillis());
        }
        if (p.exitValue() == 125 || err.contains("docker daemon") || err.contains("Cannot connect")) {
          return new ExecutionOutcome(
              Verdict.IE, out, "Docker daemon unavailable (UNVERIFIED): " + err, p.exitValue(), 0L);
        }
        return new ExecutionOutcome(
            p.exitValue() == 0 ? Verdict.AC : Verdict.RE, out, err, p.exitValue(), 0L);
      } catch (IOException | InterruptedException ex) {
        if (ex instanceof InterruptedException) {
          Thread.currentThread().interrupt();
        }
        return new ExecutionOutcome(
            Verdict.IE, "", "Docker execution failed/unavailable: " + ex.getMessage(), -1, 0L);
      }
    }
  }
}
