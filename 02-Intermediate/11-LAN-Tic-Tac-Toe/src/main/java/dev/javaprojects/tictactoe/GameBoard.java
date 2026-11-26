package dev.javaprojects.tictactoe;

import java.util.Arrays;
import java.util.Objects;

/**
 * Pure server-authoritative 3x3 Tic-Tac-Toe state engine tracking moves, win lines, draw state,
 * and rematch starting-player rotation.
 */
public final class GameBoard {
  /** All 8 winning line index triplets over cells {@code 0..8}. */
  public static final int[][] WIN_LINES = {
    {0, 1, 2},
    {3, 4, 5},
    {6, 7, 8},
    {0, 3, 6},
    {1, 4, 7},
    {2, 5, 8},
    {0, 4, 8},
    {2, 4, 6}
  };

  /** Player mark symbols. */
  public enum Symbol {
    X('X'),
    O('O');

    private final char marker;

    Symbol(char marker) {
      this.marker = marker;
    }

    /** Returns {@code 'X'} or {@code 'O'}. */
    public char marker() {
      return marker;
    }

    /** Returns the opposing symbol. */
    public Symbol opposite() {
      return this == X ? O : X;
    }

    /** Parses {@code 'X'} or {@code 'O'} cleanly. */
    public static Symbol fromMarker(char ch) {
      return switch (Character.toUpperCase(ch)) {
        case 'X' -> X;
        case 'O' -> O;
        default -> throw new TicTacToeException("Invalid player symbol: " + ch);
      };
    }
  }

  /** Outcome emitted when a game finishes via win or draw. */
  public record GameResult(Symbol winner, boolean draw, int[] winningLine) {
    /** Copies winning line defensively. */
    public GameResult {
      winningLine = winningLine == null ? new int[0] : winningLine.clone();
    }

    @Override
    public boolean equals(Object obj) {
      if (this == obj) {
        return true;
      }
      if (!(obj instanceof GameResult other)) {
        return false;
      }
      return winner == other.winner
          && draw == other.draw
          && Arrays.equals(winningLine, other.winningLine);
    }

    @Override
    public int hashCode() {
      int res = Objects.hash(winner, draw);
      return 31 * res + Arrays.hashCode(winningLine);
    }

    @Override
    public String toString() {
      return "GameResult[winner="
          + winner
          + ", draw="
          + draw
          + ", line="
          + Arrays.toString(winningLine)
          + "]";
    }
  }

  private final char[] cells = new char[9];
  private Symbol firstPlayer;
  private Symbol currentTurn;
  private GameResult result;

  /** Initializes an empty 3x3 board with {@code firstPlayer} moving first. */
  public GameBoard(Symbol firstPlayer) {
    reset(firstPlayer);
  }

  /** Clears board cells and sets {@code startingPlayer} for the new round. */
  public synchronized void reset(Symbol startingPlayer) {
    Objects.requireNonNull(startingPlayer, "startingPlayer must not be null");
    Arrays.fill(cells, '.');
    this.firstPlayer = startingPlayer;
    this.currentTurn = startingPlayer;
    this.result = null;
  }

  /** Resets the board for a rematch, swapping the first player to the opposite symbol. */
  public synchronized Symbol resetForRematch() {
    Symbol nextFirst = firstPlayer.opposite();
    reset(nextFirst);
    return nextFirst;
  }

  /**
   * Applies an authoritative move for {@code player} at {@code cell (0..8)}. Throws {@link
   * TicTacToeException} on out-of-range cell, wrong turn, occupied cell, or finished game.
   */
  public synchronized void applyMove(Symbol player, int cell) {
    Objects.requireNonNull(player, "player must not be null");
    if (result != null) {
      throw new TicTacToeException("Game has already finished");
    }
    if (cell < 0 || cell >= 9) {
      throw new TicTacToeException("Cell index out of range 0..8: " + cell);
    }
    if (player != currentTurn) {
      throw new TicTacToeException("Not " + player + "'s turn (current turn: " + currentTurn + ")");
    }
    if (cells[cell] != '.') {
      throw new TicTacToeException("Cell " + cell + " is already occupied by " + cells[cell]);
    }
    cells[cell] = player.marker();

    for (int[] line : WIN_LINES) {
      char a = cells[line[0]];
      if (a != '.' && a == cells[line[1]] && a == cells[line[2]]) {
        result = new GameResult(Symbol.fromMarker(a), false, line);
        return;
      }
    }
    if (isBoardFull()) {
      result = new GameResult(null, true, new int[0]);
      return;
    }
    currentTurn = currentTurn.opposite();
  }

  /** Overwrites local board state cleanly from an authoritative server snapshot string. */
  public synchronized void syncState(
      String encodedBoard, Symbol nextTurn, GameResult serverResult) {
    if (encodedBoard == null || encodedBoard.length() != 9) {
      throw new TicTacToeException("Invalid board snapshot: " + encodedBoard);
    }
    for (int i = 0; i < 9; i++) {
      char c = encodedBoard.charAt(i);
      if (c != '.' && c != 'X' && c != 'O') {
        throw new TicTacToeException("Invalid board char '" + c + "' in snapshot");
      }
      cells[i] = c;
    }
    this.currentTurn = Objects.requireNonNull(nextTurn, "nextTurn must not be null");
    this.result = serverResult;
  }

  /** Encodes the 9 cells as a compact string ({@code .}, {@code X}, {@code O}). */
  public synchronized String encodedBoard() {
    return new String(cells);
  }

  /** Returns the character at cell {@code index (0..8)}. */
  public synchronized char cellAt(int index) {
    return cells[index];
  }

  /** Returns whose turn is currently active. */
  public synchronized Symbol currentTurn() {
    return currentTurn;
  }

  /** Returns the game outcome if completed, or {@code null} while in progress. */
  public synchronized GameResult result() {
    return result;
  }

  /** Returns which player started the active round. */
  public synchronized Symbol firstPlayer() {
    return firstPlayer;
  }

  private boolean isBoardFull() {
    for (char c : cells) {
      if (c == '.') {
        return false;
      }
    }
    return true;
  }
}
