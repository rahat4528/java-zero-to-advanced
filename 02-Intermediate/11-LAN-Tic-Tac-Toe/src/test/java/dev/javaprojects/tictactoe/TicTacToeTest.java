package dev.javaprojects.tictactoe;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.GraphicsEnvironment;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

class TicTacToeTest {
  private static final int[][] WIN_FILLERS = {
    {3, 4}, // when 0,1,2 win
    {0, 1}, // when 3,4,5 win
    {0, 1}, // when 6,7,8 win
    {1, 2}, // when 0,3,6 win
    {0, 2}, // when 1,4,7 win
    {0, 1}, // when 2,5,8 win
    {1, 2}, // when 0,4,8 win
    {0, 1} // when 2,4,6 win
  };

  @Test
  void testsAllEightWinLinesForBothSymbolsDrawAndInvalidMoves() {
    for (GameBoard.Symbol winner : GameBoard.Symbol.values()) {
      for (int lineIdx = 0; lineIdx < GameBoard.WIN_LINES.length; lineIdx++) {
        int[] winLine = GameBoard.WIN_LINES[lineIdx];
        int[] loserCells = WIN_FILLERS[lineIdx];
        GameBoard board = new GameBoard(winner);
        GameBoard.Symbol loser = winner.opposite();

        board.applyMove(winner, winLine[0]);
        board.applyMove(loser, loserCells[0]);
        board.applyMove(winner, winLine[1]);
        board.applyMove(loser, loserCells[1]);
        board.applyMove(winner, winLine[2]);

        GameBoard.GameResult result = board.result();
        assertNotNull(result);
        assertEquals(winner, result.winner());
        assertArrayEquals(winLine, result.winningLine());
      }
    }

    // Draw scenario: X O X / X O O / O X X
    GameBoard drawBoard = new GameBoard(GameBoard.Symbol.X);
    int[] moves = {0, 1, 2, 4, 3, 5, 7, 6, 8};
    GameBoard.Symbol turn = GameBoard.Symbol.X;
    for (int cell : moves) {
      drawBoard.applyMove(turn, cell);
      turn = turn.opposite();
    }
    assertTrue(drawBoard.result().draw());

    // Invalid moves rejected: wrong turn, occupied, out-of-range, post-finish
    GameBoard errBoard = new GameBoard(GameBoard.Symbol.X);
    assertThrows(TicTacToeException.class, () -> errBoard.applyMove(GameBoard.Symbol.O, 0));
    assertThrows(TicTacToeException.class, () -> errBoard.applyMove(GameBoard.Symbol.X, -1));
    assertThrows(TicTacToeException.class, () -> errBoard.applyMove(GameBoard.Symbol.X, 9));
    errBoard.applyMove(GameBoard.Symbol.X, 0);
    assertThrows(TicTacToeException.class, () -> errBoard.applyMove(GameBoard.Symbol.O, 0));
    assertThrows(TicTacToeException.class, () -> drawBoard.applyMove(GameBoard.Symbol.X, 0));
  }

  @Test
  void validatesProtocolEncodeDecodeRoundTripsAndMalformedRejection() {
    List<Protocol.Packet> packets =
        List.of(
            new Protocol.Hello("Alice"),
            new Protocol.Start(GameBoard.Symbol.O, GameBoard.Symbol.X),
            new Protocol.Move(4),
            new Protocol.Update("X...O....", GameBoard.Symbol.O),
            new Protocol.Result("win", GameBoard.Symbol.X, new int[] {0, 4, 8}),
            new Protocol.Result("draw", null, new int[0]),
            new Protocol.Rematch(GameBoard.Symbol.O),
            new Protocol.Ping(),
            new Protocol.Bye("Done"),
            new Protocol.ErrorMsg("Occupied"));

    for (Protocol.Packet p : packets) {
      String encoded = Protocol.encode(p);
      Protocol.Packet decoded = Protocol.decode(encoded);
      assertEquals(p.getClass(), decoded.getClass());
    }
    assertThrows(TicTacToeException.class, () -> Protocol.decode("UNKNOWN|1"));
    assertThrows(TicTacToeException.class, () -> Protocol.decode("MOVE|notanint"));
    assertThrows(TicTacToeException.class, () -> Protocol.decode(""));
  }

  @Test
  void localhostIntegrationFullGameRematchAndMidGameDisconnect() throws Exception {
    BlockingQueue<String> hostStatuses = new LinkedBlockingQueue<>();
    BlockingQueue<String> clientStatuses = new LinkedBlockingQueue<>();
    BlockingQueue<String> hostNotices = new LinkedBlockingQueue<>();
    BlockingQueue<String> clientNotices = new LinkedBlockingQueue<>();

    try (NetPeer hostPeer = NetPeer.hostOn(0)) {
      int port = hostPeer.localPort();
      try (GameController hostCtrl =
          new GameController(
              true,
              "HostAlice",
              hostPeer,
              new GameController.ViewListener() {
                @Override
                public void onStateUpdated(
                    String board,
                    GameBoard.Symbol mine,
                    GameBoard.Symbol turn,
                    GameBoard.GameResult res,
                    String status) {
                  hostStatuses.add(board + "|" + turn + "|" + status);
                }

                @Override
                public void onNotice(String message) {
                  hostNotices.add(message);
                }
              })) {
        hostCtrl.start();

        try (NetPeer clientPeer = NetPeer.connectTo("127.0.0.1", port);
            GameController clientCtrl =
                new GameController(
                    false,
                    "ClientBob",
                    clientPeer,
                    new GameController.ViewListener() {
                      @Override
                      public void onStateUpdated(
                          String board,
                          GameBoard.Symbol mine,
                          GameBoard.Symbol turn,
                          GameBoard.GameResult res,
                          String status) {
                        clientStatuses.add(board + "|" + turn + "|" + status);
                      }

                      @Override
                      public void onNotice(String message) {
                        clientNotices.add(message);
                      }
                    })) {
          clientCtrl.start();
          awaitSubstring(clientStatuses, ".........|X|Joined game!", clientNotices);
          awaitSubstring(hostStatuses, "ClientBob connected!", hostNotices);

          // Play scripted game over TCP: X wins main diagonal 0, 4, 8
          hostCtrl.requestMove(0);
          awaitSubstring(clientStatuses, "X........|O|", clientNotices);
          clientCtrl.requestMove(3);
          awaitSubstring(hostStatuses, "X..O.....|X|", hostNotices);
          hostCtrl.requestMove(4);
          awaitSubstring(clientStatuses, "X..OX....|O|", clientNotices);
          clientCtrl.requestMove(5);
          awaitSubstring(hostStatuses, "X..OXO...|X|", hostNotices);
          hostCtrl.requestMove(8);

          awaitSubstring(clientStatuses, "Winner: X!", clientNotices);
          assertEquals(GameBoard.Symbol.X, clientCtrl.board().result().winner());

          // Rematch swaps starting player from X to O
          clientCtrl.requestRematch();
          awaitSubstring(clientStatuses, ".........|O|Rematch!", clientNotices);
          assertEquals(GameBoard.Symbol.O, hostCtrl.board().firstPlayer());
          assertEquals(".........", clientCtrl.board().encodedBoard());
        }
        // Client closed mid-session -> Host detects disconnect cleanly
        awaitSubstring(hostNotices, "Disconnected:", hostStatuses);
      }
    }
  }

  @Test
  void uiSmokeTestBuildsAndDisposesFrameOnEdt() throws Exception {
    Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Requires non-headless display");
    try (NetPeer host = NetPeer.hostOn(0)) {
      SwingUtilities.invokeAndWait(
          () -> {
            TicTacToeFrame frame =
                new TicTacToeFrame("Smoke Host", host, true, "Tester");
            frame.onStateUpdated(
                "XOX......", GameBoard.Symbol.X, GameBoard.Symbol.O, null, "Turn: O");
            assertEquals("Turn: O", frame.statusText());
            frame.dispose();
          });
    }
  }

  private static void awaitSubstring(
      BlockingQueue<String> queue, String sub, BlockingQueue<String> notices)
      throws InterruptedException {
    List<String> seen = new java.util.ArrayList<>();
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
    while (System.nanoTime() < deadline) {
      String msg = queue.poll(300, TimeUnit.MILLISECONDS);
      if (msg != null) {
        seen.add(msg);
        if (msg.contains(sub)) {
          return;
        }
      }
    }
    throw new AssertionError(
        "Timed out awaiting '" + sub + "'; seen=" + seen + "; notices=" + notices);
  }
}
