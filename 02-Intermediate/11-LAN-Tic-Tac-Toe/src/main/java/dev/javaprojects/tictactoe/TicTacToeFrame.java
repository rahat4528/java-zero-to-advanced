package dev.javaprojects.tictactoe;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.Objects;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;

/** Swing 3x3 LAN Tic-Tac-Toe board highlighting winning triplets and turn status cleanly. */
public final class TicTacToeFrame extends JFrame implements GameController.ViewListener {
  private static final long serialVersionUID = 1L;
  private static final Color WIN_BG = new Color(187, 247, 208);

  private final transient GameController controller;
  private final JButton[] cells = new JButton[9];
  private final JLabel statusLabel = new JLabel("Connecting...", SwingConstants.CENTER);
  private final JLabel noticeLabel = new JLabel(" ", SwingConstants.CENTER);
  private final JButton rematchButton = new JButton("Rematch");

  /** Constructs the Swing frame and connects {@code controller} callbacks on EDT. */
  public TicTacToeFrame(String windowTitle, NetPeer peer, boolean host, String playerName) {
    super(windowTitle);
    this.controller =
        new GameController(host, playerName, Objects.requireNonNull(peer), this);
    setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
    setLayout(new BorderLayout(8, 8));

    statusLabel.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 16));
    statusLabel.setBorder(BorderFactory.createEmptyBorder(8, 10, 4, 10));
    add(statusLabel, BorderLayout.NORTH);

    final JPanel grid = new JPanel(new GridLayout(3, 3, 6, 6));
    grid.setBorder(BorderFactory.createEmptyBorder(6, 12, 6, 12));
    Font cellFont = new Font(Font.SANS_SERIF, Font.BOLD, 34);
    for (int i = 0; i < 9; i++) {
      final int idx = i;
      JButton btn = new JButton("");
      btn.setFont(cellFont);
      btn.setPreferredSize(new Dimension(100, 100));
      btn.setBackground(Color.WHITE);
      btn.addActionListener(e -> controller.requestMove(idx));
      cells[i] = btn;
      grid.add(btn);
    }
    add(grid, BorderLayout.CENTER);

    final JPanel south = new JPanel(new BorderLayout(4, 4));
    south.add(noticeLabel, BorderLayout.NORTH);
    final JPanel actions = new JPanel(new FlowLayout(FlowLayout.CENTER, 10, 6));
    rematchButton.setEnabled(false);
    rematchButton.addActionListener(e -> controller.requestRematch());
    JButton quitBtn = new JButton("Disconnect");
    quitBtn.addActionListener(e -> dispose());
    actions.add(rematchButton);
    actions.add(quitBtn);
    south.add(actions, BorderLayout.SOUTH);
    add(south, BorderLayout.SOUTH);

    addWindowListener(
        new WindowAdapter() {
          @Override
          public void windowClosed(WindowEvent e) {
            controller.close();
          }
        });

    pack();
    setLocationRelativeTo(null);
  }

  /** Starts underlying TCP listen/connect threads. */
  public void startGame() {
    controller.start();
  }

  /** Returns current top status text (accessible in UI smoke tests). */
  public String statusText() {
    return statusLabel.getText();
  }

  @Override
  public void onStateUpdated(
      String encodedBoard,
      GameBoard.Symbol mySymbol,
      GameBoard.Symbol currentTurn,
      GameBoard.GameResult result,
      String statusText) {
    Runnable apply =
        () -> {
          statusLabel.setText(statusText);
          noticeLabel.setText(" ");
          for (int i = 0; i < 9; i++) {
            char c = encodedBoard.charAt(i);
            cells[i].setText(c == '.' ? "" : String.valueOf(c));
            cells[i].setBackground(Color.WHITE);
            cells[i].setEnabled(result == null && c == '.' && currentTurn == mySymbol);
          }
          if (result != null && !result.draw()) {
            for (int idx : result.winningLine()) {
              if (idx >= 0 && idx < 9) {
                cells[idx].setBackground(WIN_BG);
              }
            }
          }
          rematchButton.setEnabled(result != null);
        };
    if (SwingUtilities.isEventDispatchThread()) {
      apply.run();
    } else {
      SwingUtilities.invokeLater(apply);
    }
  }

  @Override
  public void onNotice(String message) {
    Runnable apply = () -> noticeLabel.setText(message);
    if (SwingUtilities.isEventDispatchThread()) {
      apply.run();
    } else {
      SwingUtilities.invokeLater(apply);
    }
  }
}
