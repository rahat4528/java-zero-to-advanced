package dev.javaprojects.tictactoe;

import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.util.List;
import javax.swing.SwingUtilities;

/**
 * CLI/GUI launcher supporting {@code --host --port}, {@code --join ip:port}, and {@code --demo}.
 */
public final class Main {
  private Main() {}

  /** Launches LAN host/join Swing window or runs quick localhost verification {@code --demo}. */
  public static void main(String[] args) {
    if (args.length == 0) {
      printUsage();
      return;
    }

    boolean hostMode = false;
    String joinTarget = null;
    int port = 5555;
    String name = "Player";
    boolean demo = false;

    for (int i = 0; i < args.length; i++) {
      switch (args[i]) {
        case "--host" -> hostMode = true;
        case "--demo" -> demo = true;
        case "--port" -> {
          if (i + 1 >= args.length) {
            System.err.println("Missing port after --port");
            System.exit(1);
            return;
          }
          port = parsePort(args[++i]);
        }
        case "--join" -> {
          if (i + 1 >= args.length) {
            System.err.println("Missing ip:port after --join");
            System.exit(1);
            return;
          }
          joinTarget = args[++i];
        }
        case "--name" -> {
          if (i + 1 >= args.length) {
            System.err.println("Missing name after --name");
            System.exit(1);
            return;
          }
          name = args[++i];
        }
        case "--help", "-h" -> {
          printUsage();
          return;
        }
        default -> {
          System.err.println("Unknown option: " + args[i]);
          System.exit(1);
          return;
        }
      }
    }

    if (demo) {
      runDemo();
      return;
    }

    if (hostMode == (joinTarget != null)) {
      System.err.println("Specify either --host or --join <ip:port>");
      printUsage();
      System.exit(1);
      return;
    }

    if (GraphicsEnvironment.isHeadless()) {
      System.err.println("Headless environment detected. Pass --demo for headless protocol check.");
      System.exit(1);
      return;
    }

    final boolean isHost = hostMode;
    final String playerName = name;
    try {
      final NetPeer peer;
      final String title;
      if (isHost) {
        peer = NetPeer.hostOn(port);
        List<String> ips = NetPeer.discoverLanIps();
        System.out.println("Hosting LAN Tic-Tac-Toe on port " + peer.localPort());
        System.out.println("Share one of these LAN IPs: " + String.join(", ", ips));
        title = "LAN Tic-Tac-Toe (Host X - Port " + peer.localPort() + ")";
      } else {
        String[] hp = parseHostPort(joinTarget);
        peer = NetPeer.connectTo(hp[0], parsePort(hp[1]));
        title = "LAN Tic-Tac-Toe (Client O - " + joinTarget + ")";
      }

      SwingUtilities.invokeLater(
          () -> {
            TicTacToeFrame frame = new TicTacToeFrame(title, peer, isHost, playerName);
            frame.setVisible(true);
            frame.startGame();
          });
    } catch (IOException | TicTacToeException ex) {
      System.err.println("Network startup failed: " + ex.getMessage());
      System.exit(1);
    }
  }

  private static void runDemo() {
    GameBoard board = new GameBoard(GameBoard.Symbol.X);
    board.applyMove(GameBoard.Symbol.X, 0);
    board.applyMove(GameBoard.Symbol.O, 3);
    board.applyMove(GameBoard.Symbol.X, 4);
    board.applyMove(GameBoard.Symbol.O, 5);
    board.applyMove(GameBoard.Symbol.X, 8);
    System.out.println(
        "Discovered LAN IPv4 addresses: " + String.join(", ", NetPeer.discoverLanIps()));
    System.out.println("Demo Board: " + board.encodedBoard() + " -> " + board.result());
    String wire =
        Protocol.encode(new Protocol.Result("win", GameBoard.Symbol.X, new int[] {0, 4, 8}));
    System.out.println("Encoded RESULT packet: " + wire);
  }

  private static String[] parseHostPort(String target) {
    int idx = target.lastIndexOf(':');
    if (idx <= 0 || idx == target.length() - 1) {
      throw new TicTacToeException("Expected <ip>:<port>, got: " + target);
    }
    return new String[] {target.substring(0, idx), target.substring(idx + 1)};
  }

  private static int parsePort(String raw) {
    try {
      int p = Integer.parseInt(raw.trim());
      if (p < 0 || p > 65535) {
        throw new TicTacToeException("Port out of range 0..65535: " + p);
      }
      return p;
    } catch (NumberFormatException ex) {
      throw new TicTacToeException("Invalid port: " + raw, ex);
    }
  }

  private static void printUsage() {
    String msg =
        """
        Usage:
          tictactoe --host [--port 5555] [--name Alice]
          tictactoe --join <ip:port> [--name Bob]
          tictactoe --demo
        """;
    System.out.println(msg);
  }
}
