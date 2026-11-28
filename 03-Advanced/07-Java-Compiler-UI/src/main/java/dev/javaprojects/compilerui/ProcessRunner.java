package dev.javaprojects.compilerui;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;

/** Executes compiled Java classes with live UTF-8 stream piping, stdin, and timeout tree-kill. */
public final class ProcessRunner {

  /** Stream classification for live console rendering. */
  public enum StreamKind {
    STDOUT,
    STDERR
  }

  /** Captured result of a completed or timed-out child JVM execution. */
  public record RunResult(
      int exitCode, boolean timedOut, String stdout, String stderr, long durationMs) {}

  private final AtomicReference<Process> activeProcess = new AtomicReference<>();
  private final AtomicReference<BufferedWriter> stdinWriter = new AtomicReference<>();

  /** Resolves the active {@code java} executable path so launched programs use Java 21. */
  public static Path detectCurrentJavaBinary() {
    return ProcessHandle.current()
        .info()
        .command()
        .map(Path::of)
        .orElseGet(() -> Path.of(System.getProperty("java.home"), "bin", "java"));
  }

  /** Runs a compiled main class synchronously with live callbacks and a hard process-tree timeout. */
  public RunResult run(
      Path workDir,
      Path classOutputDir,
      String mainClass,
      CompileFlagPreset preset,
      Duration timeout,
      String initialStdin,
      BiConsumer<StreamKind, String> listener) {
    Objects.requireNonNull(workDir, "workDir");
    Objects.requireNonNull(classOutputDir, "classOutputDir");
    Objects.requireNonNull(mainClass, "mainClass");
    Objects.requireNonNull(preset, "preset");
    Objects.requireNonNull(timeout, "timeout");
    Objects.requireNonNull(listener, "listener");
    if (timeout.isNegative() || timeout.isZero()) {
      throw new CompilerException("Timeout must be positive.");
    }

    List<String> command = new ArrayList<>();
    command.add(detectCurrentJavaBinary().toString());
    command.addAll(preset.toRuntimeArgs(classOutputDir, mainClass));

    long startNanos = System.nanoTime();
    ProcessBuilder pb = new ProcessBuilder(command);
    pb.directory(workDir.toFile());

    try {
      Process process = pb.start();
      activeProcess.set(process);
      BufferedWriter writer =
          new BufferedWriter(
              new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8));
      stdinWriter.set(writer);
      if (initialStdin != null && !initialStdin.isEmpty()) {
        writer.write(initialStdin);
        writer.flush();
      }
      if (initialStdin != null) {
        writer.close();
        stdinWriter.set(null);
      }

      StringBuilder outBuf = new StringBuilder();
      StringBuilder errBuf = new StringBuilder();
      Thread outThread =
          startReaderThread(
              "compilerui-stdout", process.getInputStream(), StreamKind.STDOUT, outBuf, listener);
      Thread errThread =
          startReaderThread(
              "compilerui-stderr", process.getErrorStream(), StreamKind.STDERR, errBuf, listener);

      boolean finished = process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
      boolean timedOut = !finished;
      if (timedOut) {
        terminateProcessTree(process.toHandle());
        process.waitFor(2, TimeUnit.SECONDS);
      }

      outThread.join(2000);
      errThread.join(2000);
      long durationMs = (System.nanoTime() - startNanos) / 1_000_000L;
      int exitCode = timedOut ? -1 : process.exitValue();
      return new RunResult(exitCode, timedOut, outBuf.toString(), errBuf.toString(), durationMs);
    } catch (IOException ex) {
      throw new CompilerException("Failed starting compiled Java process: " + mainClass, ex);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      stopRunningProcess();
      throw new CompilerException("Process execution interrupted", ex);
    } finally {
      BufferedWriter w = stdinWriter.getAndSet(null);
      if (w != null) {
        try {
          w.close();
        } catch (IOException ignored) {
          // Process stdin already closing.
        }
      }
      activeProcess.set(null);
    }
  }

  /** Sends one interactive line to the active process stdin if still running. */
  public void sendStdinLine(String line) {
    BufferedWriter writer = stdinWriter.get();
    if (writer == null) {
      return;
    }
    try {
      writer.write(line);
      writer.newLine();
      writer.flush();
    } catch (IOException ex) {
      throw new CompilerException("Failed writing to running process stdin", ex);
    }
  }

  /** Force-stops the currently running process tree immediately. */
  public void stopRunningProcess() {
    Process proc = activeProcess.get();
    if (proc != null && proc.isAlive()) {
      terminateProcessTree(proc.toHandle());
    }
  }

  /** Kills descendant processes before forcibly terminating the root process handle. */
  static void terminateProcessTree(ProcessHandle root) {
    List<ProcessHandle> descendants = root.descendants().toList();
    for (int i = descendants.size() - 1; i >= 0; i--) {
      ProcessHandle child = descendants.get(i);
      if (child.isAlive()) {
        child.destroyForcibly();
      }
    }
    if (root.isAlive()) {
      root.destroyForcibly();
    }
  }

  private static Thread startReaderThread(
      String name,
      InputStream stream,
      StreamKind kind,
      StringBuilder accumulator,
      BiConsumer<StreamKind, String> listener) {
    Thread thread =
        new Thread(
            () -> {
              try (BufferedReader reader =
                  new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                char[] buf = new char[1024];
                int read;
                while ((read = reader.read(buf)) != -1) {
                  String chunk = new String(buf, 0, read);
                  synchronized (accumulator) {
                    accumulator.append(chunk);
                  }
                  listener.accept(kind, chunk);
                }
              } catch (IOException ignored) {
                // Stream closed cleanly when child process terminates.
              }
            },
            name);
    thread.setDaemon(true);
    thread.start();
    return thread;
  }
}
