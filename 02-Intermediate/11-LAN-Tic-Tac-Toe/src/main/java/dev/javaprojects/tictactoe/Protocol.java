package dev.javaprojects.tictactoe;

import java.util.Locale;
import java.util.Objects;

/**
 * Line-based protocol codec covering {@code HELLO}, {@code START}, {@code MOVE}, {@code UPDATE},
 * {@code RESULT}, {@code REMATCH}, {@code PING}, {@code BYE}, and {@code ERROR}.
 */
public final class Protocol {
  private Protocol() {}

  /** Sealed hierarchy of Tic-Tac-Toe network packets. */
  public sealed interface Packet
      permits Hello, Start, Move, Update, Result, Rematch, Ping, Bye, ErrorMsg {}

  /** Handshake message carrying player label. */
  public record Hello(String playerName) implements Packet {}

  /** Round start packet telling client its assigned symbol ({@code X|O}) and first player. */
  public record Start(GameBoard.Symbol symbol, GameBoard.Symbol first) implements Packet {}

  /** Client move attempt at cell index {@code 0..8}. */
  public record Move(int cell) implements Packet {}

  /** Authoritative board update from server after every valid move or rematch reset. */
  public record Update(String board, GameBoard.Symbol turn) implements Packet {}

  /** End-of-round verdict packet (`win` or `draw` plus 3 winning cell indices when won). */
  public record Result(String kind, GameBoard.Symbol winner, int[] line) implements Packet {
    /** Copies line indices defensively. */
    public Result {
      line = line == null ? new int[0] : line.clone();
    }
  }

  /** Rematch signal requesting or announcing round restart with swapped starter. */
  public record Rematch(GameBoard.Symbol nextFirst) implements Packet {}

  /** Periodic 5-second keepalive heartbeat packet. */
  public record Ping() implements Packet {}

  /** Graceful disconnect notification. */
  public record Bye(String reason) implements Packet {}

  /** Validation or protocol error packet. */
  public record ErrorMsg(String message) implements Packet {}

  /** Encodes {@code packet} to a single UTF-8 wire line without embedded newlines. */
  public static String encode(Packet packet) {
    Objects.requireNonNull(packet, "packet must not be null");
    return switch (packet) {
      case Hello h -> "HELLO|" + sanitize(h.playerName());
      case Start s -> "START|" + s.symbol().marker() + "|" + s.first().marker();
      case Move m -> "MOVE|" + m.cell();
      case Update u -> "UPDATE|" + u.board() + "|" + u.turn().marker();
      case Result r -> {
        if ("draw".equals(r.kind())) {
          yield "RESULT|draw|-|";
        }
        String lineStr =
            r.line().length == 3 ? (r.line()[0] + "," + r.line()[1] + "," + r.line()[2]) : "";
        yield "RESULT|win|" + r.winner().marker() + "|" + lineStr;
      }
      case Rematch rem ->
          "REMATCH|" + (rem.nextFirst() == null ? "-" : String.valueOf(rem.nextFirst().marker()));
      case Ping p -> "PING";
      case Bye b -> "BYE|" + sanitize(b.reason());
      case ErrorMsg e -> "ERROR|" + sanitize(e.message());
    };
  }

  /** Decodes a raw protocol line into a typed {@link Packet}. */
  public static Packet decode(String line) {
    if (line == null || line.isBlank()) {
      throw new TicTacToeException("Empty protocol frame");
    }
    String[] parts = line.split("\\|", -1);
    String type = parts[0].trim().toUpperCase(Locale.ROOT);
    return switch (type) {
      case "HELLO" -> {
        requireParts(parts, 2, type);
        yield new Hello(parts[1]);
      }
      case "START" -> {
        requireParts(parts, 3, type);
        yield new Start(
            GameBoard.Symbol.fromMarker(parts[1].charAt(0)),
            GameBoard.Symbol.fromMarker(parts[2].charAt(0)));
      }
      case "MOVE" -> {
        requireParts(parts, 2, type);
        try {
          yield new Move(Integer.parseInt(parts[1].trim()));
        } catch (NumberFormatException ex) {
          throw new TicTacToeException("Invalid MOVE cell: " + parts[1], ex);
        }
      }
      case "UPDATE" -> {
        requireParts(parts, 3, type);
        yield new Update(parts[1], GameBoard.Symbol.fromMarker(parts[2].charAt(0)));
      }
      case "RESULT" -> decodeResult(parts);
      case "REMATCH" -> {
        requireParts(parts, 2, type);
        GameBoard.Symbol next =
            "-".equals(parts[1]) ? null : GameBoard.Symbol.fromMarker(parts[1].charAt(0));
        yield new Rematch(next);
      }
      case "PING" -> new Ping();
      case "BYE" -> new Bye(parts.length > 1 ? parts[1] : "");
      case "ERROR" -> new ErrorMsg(parts.length > 1 ? parts[1] : "Protocol error");
      default -> throw new TicTacToeException("Unknown protocol command: " + type);
    };
  }

  private static Result decodeResult(String[] parts) {
    requireParts(parts, 4, "RESULT");
    String kind = parts[1].trim().toLowerCase(Locale.ROOT);
    if ("draw".equals(kind)) {
      return new Result("draw", null, new int[0]);
    }
    if (!"win".equals(kind)) {
      throw new TicTacToeException("Invalid RESULT kind: " + kind);
    }
    GameBoard.Symbol winner = GameBoard.Symbol.fromMarker(parts[2].charAt(0));
    String[] idxTokens = parts[3].split(",");
    if (idxTokens.length != 3) {
      throw new TicTacToeException("Winning RESULT requires 3 indices");
    }
    try {
      int[] line = {
        Integer.parseInt(idxTokens[0].trim()),
        Integer.parseInt(idxTokens[1].trim()),
        Integer.parseInt(idxTokens[2].trim())
      };
      return new Result("win", winner, line);
    } catch (NumberFormatException ex) {
      throw new TicTacToeException("Invalid winning line indices in RESULT", ex);
    }
  }

  private static void requireParts(String[] parts, int expected, String cmd) {
    if (parts.length < expected) {
      throw new TicTacToeException("Malformed " + cmd + " frame");
    }
  }

  private static String sanitize(String raw) {
    if (raw == null) {
      return "";
    }
    return raw.replace('\r', ' ').replace('\n', ' ').replace('|', '/');
  }
}
