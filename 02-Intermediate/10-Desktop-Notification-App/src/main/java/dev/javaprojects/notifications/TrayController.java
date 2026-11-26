package dev.javaprojects.notifications;

import java.awt.AWTException;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.MenuItem;
import java.awt.PopupMenu;
import java.awt.RenderingHints;
import java.awt.SystemTray;
import java.awt.TrayIcon;
import java.awt.image.BufferedImage;
import java.util.Objects;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;

/**
 * Manages OS {@link SystemTray} icon lifecycle, context actions ({@code Show Window}, {@code Pause
 * All}, {@code Snooze Last 10 min}, {@code Quit}), and automatic Swing dialog fallback when system
 * tray support is absent.
 */
public final class TrayController {
  /** Callback interface decoupling notification display from OS tray or modal popups in tests. */
  @FunctionalInterface
  public interface AlertSink {
    /** Delivers a desktop notification alert to the user. */
    void notify(String title, String message);
  }

  private TrayIcon trayIcon;
  private MenuItem pauseMenuItem;
  private boolean trayInstalled;

  /** Installs tray icon if supported on this OS/desktop; returns {@code true} when active. */
  public boolean installIfSupported(
      Runnable onShow,
      Runnable onTogglePause,
      Runnable onSnoozeLast,
      Runnable onQuit) {
    Objects.requireNonNull(onShow, "onShow must not be null");
    Objects.requireNonNull(onTogglePause, "onTogglePause must not be null");
    Objects.requireNonNull(onSnoozeLast, "onSnoozeLast must not be null");
    Objects.requireNonNull(onQuit, "onQuit must not be null");

    if (!SystemTray.isSupported()) {
      trayInstalled = false;
      return false;
    }

    final PopupMenu menu = new PopupMenu();
    MenuItem showItem = new MenuItem("Show Window");
    showItem.addActionListener(e -> SwingUtilities.invokeLater(onShow));
    pauseMenuItem = new MenuItem("Pause All");
    pauseMenuItem.addActionListener(e -> SwingUtilities.invokeLater(onTogglePause));
    MenuItem snoozeItem = new MenuItem("Snooze Last 10 min");
    snoozeItem.addActionListener(e -> SwingUtilities.invokeLater(onSnoozeLast));
    MenuItem quitItem = new MenuItem("Quit");
    quitItem.addActionListener(e -> SwingUtilities.invokeLater(onQuit));

    menu.add(showItem);
    menu.add(pauseMenuItem);
    menu.add(snoozeItem);
    menu.addSeparator();
    menu.add(quitItem);

    trayIcon = new TrayIcon(buildBellIcon(), "Desktop Notifications", menu);
    trayIcon.setImageAutoSize(true);
    trayIcon.addActionListener(e -> SwingUtilities.invokeLater(onShow));

    try {
      SystemTray.getSystemTray().add(trayIcon);
      trayInstalled = true;
      return true;
    } catch (AWTException | UnsupportedOperationException | SecurityException ex) {
      trayInstalled = false;
      return false;
    }
  }

  /** Returns {@code true} if an OS tray icon was successfully registered. */
  public boolean isTrayInstalled() {
    return trayInstalled;
  }

  /** Synchronizes the tray menu pause item label with current pause state. */
  public void updatePauseLabel(boolean paused) {
    if (pauseMenuItem != null) {
      pauseMenuItem.setLabel(paused ? "Resume All" : "Pause All");
    }
  }

  /** Displays alert via {@code TrayIcon.displayMessage} or Swing dialog fallback. */
  public void displayPopup(Component fallbackParent, String title, String message) {
    if (trayInstalled && trayIcon != null) {
      trayIcon.displayMessage(title, message, TrayIcon.MessageType.INFO);
      return;
    }
    JOptionPane.showMessageDialog(
        fallbackParent, message, title, JOptionPane.INFORMATION_MESSAGE);
  }

  /** Removes installed {@link TrayIcon} on shutdown cleanly. */
  public void uninstall() {
    if (trayInstalled && trayIcon != null && SystemTray.isSupported()) {
      SystemTray.getSystemTray().remove(trayIcon);
      trayInstalled = false;
    }
  }

  private static Image buildBellIcon() {
    BufferedImage img = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
    Graphics2D g2 = img.createGraphics();
    try {
      g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      g2.setColor(new Color(37, 99, 235));
      g2.fillOval(1, 1, 14, 14);
      g2.setColor(Color.WHITE);
      g2.setStroke(new BasicStroke(1.6f));
      g2.drawArc(5, 4, 6, 7, 0, 180);
      g2.drawLine(4, 11, 12, 11);
      g2.fillOval(7, 12, 2, 2);
    } finally {
      g2.dispose();
    }
    return img;
  }
}
