package dev.javaprojects.fileexplorer;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;

/**
 * Lazy-loading directory tree builder supplying child folders on expand via dummy placeholder
 * nodes so large trees stay responsive cleanly.
 */
public final class FolderTreeModel {
  /** Marker user-object placed inside unexpanded directory nodes. */
  private static final String PLACEHOLDER = "...";

  private FolderTreeModel() {}

  /** Builds a tree model anchored at {@code rootDir}. */
  public static DefaultTreeModel createRootModel(Path rootDir, boolean includeHidden) {
    DefaultMutableTreeNode rootNode = new DefaultMutableTreeNode(new NodeRef(rootDir));
    loadChildren(rootNode, includeHidden);
    return new DefaultTreeModel(rootNode);
  }

  /** Populates direct child directory nodes if placeholder-backed or forced refresh. */
  public static void loadChildren(DefaultMutableTreeNode node, boolean includeHidden) {
    Object userObj = node.getUserObject();
    if (!(userObj instanceof NodeRef ref)) {
      return;
    }
    node.removeAllChildren();
    try {
      List<FileOps.FileEntry> children = FileOps.listDirectory(ref.path(), includeHidden);
      for (FileOps.FileEntry entry : children) {
        if (entry.directory() && !entry.symbolicLink()) {
          DefaultMutableTreeNode childNode = new DefaultMutableTreeNode(new NodeRef(entry.path()));
          if (hasSubDirectoriesQuietly(entry.path(), includeHidden)) {
            childNode.add(new DefaultMutableTreeNode(PLACEHOLDER));
          }
          node.add(childNode);
        }
      }
    } catch (ExplorerException ignored) {
      // Unreadable directories expand to zero visible child folders without crashing.
    }
  }

  /** Checks whether an expansion event needs child population because a placeholder is present. */
  public static boolean needsLazyLoad(DefaultMutableTreeNode node) {
    return node.getChildCount() == 1
        && node.getFirstChild() instanceof DefaultMutableTreeNode child
        && PLACEHOLDER.equals(child.getUserObject());
  }

  private static boolean hasSubDirectoriesQuietly(Path dir, boolean includeHidden) {
    try {
      for (FileOps.FileEntry entry : FileOps.listDirectory(dir, includeHidden)) {
        if (entry.directory()) {
          return true;
        }
      }
    } catch (ExplorerException ignored) {
      // Ignore permission errors during lightweight expandability hint check.
    }
    return Files.isDirectory(dir) && false;
  }

  /** Tree node payload rendering display name cleanly while preserving full {@link Path}. */
  public record NodeRef(Path path) {
    @Override
    public String toString() {
      Path name = path.getFileName();
      return name == null ? path.toString() : name.toString();
    }
  }
}
