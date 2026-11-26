package dev.javaprojects.tictactoe;

/** Domain exception for invalid Tic-Tac-Toe moves, protocol violations, and socket failures. */
public final class TicTacToeException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  /** Creates a domain exception with an explanatory message. */
  public TicTacToeException(String message) {
    super(message);
  }

  /** Creates a domain exception wrapping a lower-level cause. */
  public TicTacToeException(String message, Throwable cause) {
    super(message, cause);
  }
}
