package dev.javaprojects.compilerui;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Predefined javac and runtime option presets for Java 17/21 compilation. */
public record CompileFlagPreset(
    String releaseVersion,
    boolean lintAll,
    boolean debugInfo,
    boolean enablePreview) {

  /** Validates and normalizes flag settings. */
  public CompileFlagPreset {
    Objects.requireNonNull(releaseVersion, "releaseVersion");
    if (!"17".equals(releaseVersion) && !"21".equals(releaseVersion)) {
      throw new CompilerException("Unsupported --release preset: " + releaseVersion);
    }
  }

  /** Default modern preset targeting Java 21 with full lint and debug symbols. */
  public static CompileFlagPreset defaultJava21() {
    return new CompileFlagPreset("21", true, true, false);
  }

  /** Builds argument list for {@code JavaCompiler} or CLI {@code javac}. */
  public List<String> toCompilerArgs(Path outputDir) {
    Objects.requireNonNull(outputDir, "outputDir");
    List<String> args = new ArrayList<>();
    args.add("--release");
    args.add(releaseVersion);
    if (lintAll) {
      args.add("-Xlint:all");
    }
    if (debugInfo) {
      args.add("-g");
    }
    if (enablePreview) {
      args.add("--enable-preview");
    }
    args.add("-d");
    args.add(outputDir.toAbsolutePath().toString());
    return List.copyOf(args);
  }

  /** Builds JVM launch arguments for executing compiled bytecode. */
  public List<String> toRuntimeArgs(Path classOutputDir, String mainClass) {
    Objects.requireNonNull(classOutputDir, "classOutputDir");
    Objects.requireNonNull(mainClass, "mainClass");
    List<String> args = new ArrayList<>();
    if (enablePreview) {
      args.add("--enable-preview");
    }
    args.add("-cp");
    args.add(classOutputDir.toAbsolutePath().toString());
    args.add(mainClass);
    return List.copyOf(args);
  }
}
