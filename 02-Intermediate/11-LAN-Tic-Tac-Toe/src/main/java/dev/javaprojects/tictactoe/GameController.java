package dev.javaprojects.tictactoe;

import java.io.IOException;
import java.util.Objects;

/**
 * Coordinates server-authoritative game state transitions (Host {@code X}) and synchronized remote
 * state views (Client {@code O}) over {@link NetPeer}.
 */
public final class GameController implements AutoCloseable {
  /** Listener interface notified whenever board state, status banner, or errors change. */
  public interface ViewListener {
    /** Called when board cells, active turn, or finished win/draw state updates. */
    void onStateUpdated(
        String encodedBoard,
        GameBoard.Symbol mySymbol,
        GameBoard.Symbol currentTurn,
        GameBoard.GameResult result,
        String statusText);

    /** Called cleanly if a move or protocol action fails validation or disconnect occurs. */
    void onNotice(String message);
  }

  private final boolean host;
  private final String localPlayerName;
  private final NetPeer peer;
  private final ViewListener listener;
  private final GameBoard board = new GameBoard(GameBoard.Symbol.X);

  private volatile GameBoard.Symbol mySymbol;
  private volatile boolean peerReady;
  private volatile boolean disconnected;

  /** Constructs a controller driving either the authoritative host or remote client peer. */
  public GameController(
      boolean host, String localPlayerName, NetPeer peer, ViewListener listener) {
    this.host = host;
    this.localPlayerName =
        localPlayerName == null || localPlayerName.isBlank() ? "Player" : localPlayerName.trim();
    this.peer = Objects.requireNonNull(peer, "peer must not be null");
    this.listener = Objects.requireNonNull(listener, "listener must not be null");
    this.mySymbol = host ? GameBoard.Symbol.X : GameBoard.Symbol.O;
  }

  /** Starts networking and handshake flows asynchronously. */
  public void start() {
    peer.start(this::onConnected, this::onPacket, this::onDisconnect);
  }

  /** Requests placement of {@code mySymbol} at cell {@code 0..8}. */
  public synchronized void requestMove(int cell) {
    if (disconnected) {
      listener.onNotice("Opponent disconnected; start a new session.");
      return;
    }
    if (!peerReady) {
      listener.onNotice("Waiting for opponent connection...");
      return;
    }
    if (host) {
      processHostMove(mySymbol, cell, false);
    } else {
      sendOrNotify(new Protocol.Move(cell));
    }
  }

  /** Requests round rematch (host swaps starting player and broadcasts {@code REMATCH}). */
  public synchronized void requestRematch() {
    if (disconnected || !peerReady) {
      listener.onNotice("Cannot start rematch while disconnected.");
      return;
    }
    if (host) {
      GameBoard.Symbol nextFirst = board.resetForRematch();
      sendOrNotify(new Protocol.Rematch(nextFirst));
      sendOrNotify(new Protocol.Update(board.encodedBoard(), board.currentTurn()));
      emitViewState(
          "Rematch! First player: " + nextFirst + " | Turn: " + board.currentTurn());
    } else {
      sendOrNotify(new Protocol.Rematch(null));
    }
  }

  /** Returns current local board snapshot. */
  public GameBoard board() {
    return board;
  }

  /** Returns local assigned symbol ({@code X} or {@code O}). */
  public GameBoard.Symbol mySymbol() {
    return mySymbol;
  }

  private synchronized void onConnected() {
    sendOrNotify(new Protocol.Hello(localPlayerName));
    if (host) {
      board.reset(GameBoard.Symbol.X);
      peerReady = true;
      sendOrNotify(new Protocol.Start(GameBoard.Symbol.O, GameBoard.Symbol.X));
      emitViewState("Opponent joined! Your symbol: X | Turn: X");
    }
  }

  private synchronized void onPacket(Protocol.Packet packet) {
    if (host) {
      handlePacketOnHost(packet);
    } else {
      handlePacketOnClient(packet);
    }
  }

  private void handlePacketOnHost(Protocol.Packet packet) {
    switch (packet) {
      case Protocol.Hello hello -> {
        emitViewState(
            hello.playerName() + " connected! You are X | Turn: " + board.currentTurn());
      }
      case Protocol.Move move -> processHostMove(GameBoard.Symbol.O, move.cell(), true);
      case Protocol.Rematch unused -> requestRematch();
      case Protocol.ErrorMsg err -> listener.onNotice("Remote error: " + err.message());
      default -> {}
    }
  }

  private void handlePacketOnClient(Protocol.Packet packet) {
    switch (packet) {
      case Protocol.Hello hello -> listener.onNotice("Connected to host " + hello.playerName());
      case Protocol.Start start -> {
        this.mySymbol = start.symbol();
        board.reset(start.first());
        peerReady = true;
        emitViewState("Joined game! You are " + mySymbol + " | Turn: " + start.first());
      }
      case Protocol.Update upd -> {
        board.syncState(upd.board(), upd.turn(), null);
        emitViewState("You are " + mySymbol + " | Turn: " + upd.turn());
      }
      case Protocol.Result res -> {
        boolean isDraw = "draw".equals(res.kind());
        GameBoard.GameResult gr = new GameBoard.GameResult(res.winner(), isDraw, res.line());
        board.syncState(board.encodedBoard(), board.currentTurn(), gr);
        String msg = isDraw ? "Draw game!" : ("Winner: " + res.winner() + "!");
        emitViewState(msg);
      }
      case Protocol.Rematch rem -> {
        GameBoard.Symbol starter =
            rem.nextFirst() != null ? rem.nextFirst() : GameBoard.Symbol.O;
        board.reset(starter);
        emitViewState("Rematch! You are " + mySymbol + " | Turn: " + starter);
      }
      case Protocol.ErrorMsg err -> listener.onNotice("Move rejected: " + err.message());
      default -> {}
    }
  }

  private void processHostMove(GameBoard.Symbol player, int cell, boolean fromRemote) {
    try {
      board.applyMove(player, cell);
    } catch (TicTacToeException ex) {
      if (fromRemote) {
        sendOrNotify(new Protocol.ErrorMsg(ex.getMessage()));
      } else {
        listener.onNotice(ex.getMessage());
      }
      return;
    }

    sendOrNotify(new Protocol.Update(board.encodedBoard(), board.currentTurn()));
    GameBoard.GameResult res = board.result();
    if (res != null) {
      String kind = res.draw() ? "draw" : "win";
      sendOrNotify(new Protocol.Result(kind, res.winner(), res.winningLine()));
      String msg = res.draw() ? "Draw game!" : ("Winner: " + res.winner() + "!");
      emitViewState(msg);
    } else {
      emitViewState("You are " + mySymbol + " | Turn: " + board.currentTurn());
    }
  }

  private void onDisconnect(String reason) {
    synchronized (this) {
      disconnected = true;
      peerReady = false;
    }
    listener.onNotice("Disconnected: " + reason);
    emitViewState("Opponent disconnected (" + reason + ")");
  }

  private void emitViewState(String statusText) {
    listener.onStateUpdated(
        board.encodedBoard(), mySymbol, board.currentTurn(), board.result(), statusText);
  }

  private void sendOrNotify(Protocol.Packet packet) {
    try {
      peer.send(packet);
    } catch (IOException | TicTacToeException ex) {
      listener.onNotice("Network send failed: " + ex.getMessage());
    }
  }

  @Override
  public void close() {
    try {
      if (!disconnected) {
        peer.send(new Protocol.Bye("Player quit"));
      }
    } catch (IOException | TicTacToeException ignored) {
      // Shutting down cleanly
    }
    peer.close();
  }
}
