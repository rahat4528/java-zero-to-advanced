package dev.javaprojects.orbrush;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.Serial;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.Timer;

/** Thin Java2D Swing arena renderer and lobby control window for Orb Rush. */
public final class ArenaFrame extends JFrame {
  @Serial private static final long serialVersionUID = 1L;

  private static final Color[] PLAYER_COLORS = {
    new Color(59, 130, 246),
    new Color(239, 68, 68),
    new Color(16, 185, 129),
    new Color(245, 158, 11)
  };

  private final transient GameClient client;
  private final transient Set<Integer> pressedKeys = new HashSet<>();
  private final JLabel hudLabel = new JLabel("Orb Rush Lobby — Waiting for players");
  private final Timer frameTimer;

  /** Constructs a Swing window visualizing live interpolated snapshots for {@code client}. */
  public ArenaFrame(GameClient client, boolean isHost) {
    super("Orb Rush — Player " + client.localPlayerId());
    this.client = Objects.requireNonNull(client, "client");
    setDefaultCloseOperation(DISPOSE_ON_CLOSE);

    final JPanel topBar = new JPanel(new FlowLayout(FlowLayout.LEFT));
    topBar.add(hudLabel);
    final JButton readyBtn = new JButton("Ready");
    readyBtn.addActionListener(e -> client.sendReady());
    topBar.add(readyBtn);
    if (isHost) {
      final JButton startBtn = new JButton("Start Match");
      startBtn.addActionListener(e -> client.sendStartMatch());
      topBar.add(startBtn);
    }

    final ArenaCanvas canvas = new ArenaCanvas();
    canvas.setPreferredSize(
        new Dimension((int) GameWorld.ARENA_WIDTH, (int) GameWorld.ARENA_HEIGHT));

    final JPanel root = new JPanel(new BorderLayout());
    root.add(topBar, BorderLayout.NORTH);
    root.add(canvas, BorderLayout.CENTER);
    setContentPane(root);

    addKeyListener(
        new KeyAdapter() {
          @Override
          public void keyPressed(KeyEvent e) {
            pressedKeys.add(e.getKeyCode());
          }

          @Override
          public void keyReleased(KeyEvent e) {
            pressedKeys.remove(e.getKeyCode());
          }
        });
    setFocusable(true);

    this.frameTimer =
        new Timer(
            33,
            e -> {
              if (client.isMatchStarted() && !client.isMatchEnded()) {
                client.sendInput(computeInputMask());
              }
              updateHud();
              canvas.repaint();
            });
    this.frameTimer.start();

    addWindowListener(
        new WindowAdapter() {
          @Override
          public void windowClosed(WindowEvent event) {
            frameTimer.stop();
            client.close();
          }
        });

    pack();
    setLocationRelativeTo(null);
  }

  private int computeInputMask() {
    int mask = 0;
    if (pressedKeys.contains(KeyEvent.VK_W) || pressedKeys.contains(KeyEvent.VK_UP)) {
      mask |= GameWorld.INPUT_UP;
    }
    if (pressedKeys.contains(KeyEvent.VK_S) || pressedKeys.contains(KeyEvent.VK_DOWN)) {
      mask |= GameWorld.INPUT_DOWN;
    }
    if (pressedKeys.contains(KeyEvent.VK_A) || pressedKeys.contains(KeyEvent.VK_LEFT)) {
      mask |= GameWorld.INPUT_LEFT;
    }
    if (pressedKeys.contains(KeyEvent.VK_D) || pressedKeys.contains(KeyEvent.VK_RIGHT)) {
      mask |= GameWorld.INPUT_RIGHT;
    }
    return mask;
  }

  private void updateHud() {
    Protocol.SnapshotPacket snap = client.latestSnapshot();
    if (snap == null) {
      hudLabel.setText("Lobby: " + client.lobbyRoster());
      return;
    }
    int secs = Math.max(0, snap.remainingTicks() / GameWorld.TICK_HZ);
    final StringBuilder scores = new StringBuilder();
    for (GameWorld.PlayerState p : snap.players()) {
      scores.append("P").append(p.id()).append('=').append(p.score()).append(' ');
    }
    hudLabel.setText("Time: " + secs + "s | " + scores + "| Phase: " + snap.phase());
  }

  private final class ArenaCanvas extends JPanel {
    @Serial private static final long serialVersionUID = 1L;

    @Override
    protected void paintComponent(Graphics graphics) {
      super.paintComponent(graphics);
      Graphics2D g2 = (Graphics2D) graphics.create();
      try {
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setColor(new Color(18, 24, 38));
        g2.fillRect(0, 0, getWidth(), getHeight());

        Protocol.SnapshotPacket snap = client.latestSnapshot();
        if (snap != null) {
          for (GameWorld.OrbState orb : snap.orbs()) {
            g2.setColor(
                orb.value() >= 3 ? new Color(250, 204, 21) : new Color(56, 189, 248));
            int r = (int) GameWorld.ORB_RADIUS;
            g2.fillOval(Math.round(orb.x() - r), Math.round(orb.y() - r), r * 2, r * 2);
          }
        }
        List<GameWorld.PlayerState> players = client.interpolatedPlayers();
        for (GameWorld.PlayerState p : players) {
          if (!p.connected()) {
            continue;
          }
          g2.setColor(PLAYER_COLORS[(p.id() - 1) % PLAYER_COLORS.length]);
          int r = (int) GameWorld.PLAYER_RADIUS;
          g2.fillOval(Math.round(p.x() - r), Math.round(p.y() - r), r * 2, r * 2);
          g2.setColor(Color.WHITE);
          g2.drawString("P" + p.id(), Math.round(p.x() - 7), Math.round(p.y() + 4));
        }
      } finally {
        g2.dispose();
      }
    }
  }
}
