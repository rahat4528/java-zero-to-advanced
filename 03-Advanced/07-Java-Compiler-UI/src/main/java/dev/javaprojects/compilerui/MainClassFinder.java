package dev.javaprojects.compilerui;

import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.LineMap;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.SourcePositions;
import com.sun.source.util.TreeScanner;
import com.sun.source.util.Trees;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Objects;
import javax.lang.model.element.Modifier;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;

/** Discovers runnable Java entry classes via {@link JavacTask#parse()} AST traversal. */
public final class MainClassFinder {

  /** Discovered class containing a valid Java {@code main} entry point. */
  public record MainEntry(String binaryClassName, Path file, long line, boolean publicStatic) {}

  private MainClassFinder() {}

  /** Parses the given Java source files cleanly and lists discovered {@code main} entry points. */
  public static List<MainEntry> findMainClasses(List<Path> sourceFiles) {
    Objects.requireNonNull(sourceFiles, "sourceFiles");
    if (sourceFiles.isEmpty()) {
      return List.of();
    }
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    if (compiler == null) {
      throw new CompilerException(
          "No system Java compiler available. Run with a full JDK (not a JRE).");
    }

    DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
    List<MainEntry> found = new ArrayList<>();
    try (StandardJavaFileManager fileManager =
        compiler.getStandardFileManager(diagnostics, null, StandardCharsets.UTF_8)) {
      Iterable<? extends JavaFileObject> units = fileManager.getJavaFileObjectsFromPaths(sourceFiles);
      JavacTask task = (JavacTask) compiler.getTask(null, fileManager, diagnostics, null, null, units);
      Trees trees = Trees.instance(task);
      SourcePositions positions = trees.getSourcePositions();
      Iterable<? extends CompilationUnitTree> parsed = task.parse();
      for (CompilationUnitTree unit : parsed) {
        String pkg = unit.getPackageName() == null ? "" : unit.getPackageName().toString();
        Path file = Path.of(unit.getSourceFile().toUri());
        LineMap lineMap = unit.getLineMap();
        Deque<String> classStack = new ArrayDeque<>();
        TreeScanner<Void, Void> scanner =
            new TreeScanner<>() {
              @Override
              public Void visitClass(ClassTree node, Void unused) {
                String simple = node.getSimpleName().toString();
                if (!simple.isEmpty()) {
                  classStack.addLast(simple);
                  super.visitClass(node, unused);
                  classStack.removeLast();
                } else {
                  super.visitClass(node, unused);
                }
                return null;
              }

              @Override
              public Void visitMethod(MethodTree node, Void unused) {
                if (!classStack.isEmpty() && isMainCandidate(node)) {
                  String className = String.join("$", classStack);
                  String fqn = pkg.isEmpty() ? className : pkg + "." + className;
                  long startPos = positions.getStartPosition(unit, node);
                  long line = lineMap != null && startPos >= 0 ? lineMap.getLineNumber(startPos) : 1L;
                  boolean pubStatic =
                      node.getModifiers().getFlags().contains(Modifier.PUBLIC)
                          && node.getModifiers().getFlags().contains(Modifier.STATIC);
                  found.add(new MainEntry(fqn, file, line, pubStatic));
                }
                return null;
              }
            };
        scanner.scan(unit, null);
      }
      return List.copyOf(found);
    } catch (IOException ex) {
      throw new CompilerException("Failed reading Java sources for main discovery", ex);
    }
  }

  private static boolean isMainCandidate(MethodTree method) {
    if (!"main".equals(method.getName().toString())) {
      return false;
    }
    if (method.getReturnType() == null || !"void".equals(method.getReturnType().toString())) {
      return false;
    }
    if (method.getModifiers().getFlags().contains(Modifier.PRIVATE)) {
      return false;
    }
    List<? extends VariableTree> params = method.getParameters();
    if (params.isEmpty()) {
      return true;
    }
    if (params.size() == 1) {
      String typeText = params.get(0).getType().toString().replace("java.lang.", "");
      return "String[]".equals(typeText) || "String...".equals(typeText);
    }
    return false;
  }
}
