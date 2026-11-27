package dev.javaprojects.fileexplorer;

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;

/**
 * Browser-style directory navigation history tracking current directory, back stack, forward
 * stack, and parent {@code up()} transitions.
 */
public final class NavigationHistory {
  private final Deque<Path> backStack = new ArrayDeque<>();
  private final Deque<Path> forwardStack = new ArrayDeque<>();
  private Path current;

  /** Initializes history anchored at {@code initialDir}. */
  public NavigationHistory(Path initialDir) {
    this.current = Objects.requireNonNull(initialDir, "initialDir").toAbsolutePath().normalize();
  }

  /** Navigates to {@code nextDir}, pushing prior directory onto back stack and clearing forward. */
  public void visit(Path nextDir) {
    Path normalized = Objects.requireNonNull(nextDir, "nextDir").toAbsolutePath().normalize();
    if (normalized.equals(current)) {
      return;
    }
    backStack.push(current);
    forwardStack.clear();
    current = normalized;
  }

  /** Navigates backward if history exists and returns the resulting active directory. */
  public Path back() {
    if (!canGoBack()) {
      return current;
    }
    forwardStack.push(current);
    current = backStack.pop();
    return current;
  }

  /** Navigates forward if forward history exists and returns the resulting active directory. */
  public Path forward() {
    if (!canGoForward()) {
      return current;
    }
    backStack.push(current);
    current = forwardStack.pop();
    return current;
  }

  /** Navigates to {@code current.getParent()} if non-null and records current in back history. */
  public Path up() {
    Path parent = current.getParent();
    if (parent != null) {
      visit(parent);
    }
    return current;
  }

  /** Returns current active directory. */
  public Path current() {
    return current;
  }

  /** Returns {@code true} when back history contains at least one entry. */
  public boolean canGoBack() {
    return !backStack.isEmpty();
  }

  /** Returns {@code true} when forward history contains at least one entry. */
  public boolean canGoForward() {
    return !forwardStack.isEmpty();
  }

  /** Returns {@code true} when current directory has a parent directory. */
  public boolean canGoUp() {
    return current.getParent() != null;
  }
}
