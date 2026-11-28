package dev.javaprojects.orbrush;

import java.util.Locale;
import javax.swing.SwingUtilities;

/** CLI entry point for hosting an Orb Rush server, joining via Swing client, or running demo. */
public final class Main {
  private Main() {}

  /** Dispatches server host, join client, or deterministic lossy {@code --demo} match. */
  public static void main(String[] args) {
    try {
      run(args);
    } catch (OrbRushException ex) {
      System.err.println("Error: " + ex.getMessage());
      System.exit(2);
    }
  }

  static void run(String[] args) {
    boolean host = false;
    boolean demo = false;
    String joinTarget = null;
    int tcpPort = 6500;
    String playerName = "Player";

    for (int index = 0; index < args.length; index++) {
      String arg = args[index];
      switch (arg) {
        case "--help", "-h" -> {
          printUsage();
          return;
        }
        case "--host" -> host = true;
        case "--demo" -> demo = true;
        case "--port" -> {
          if (index + 1 >= args.length) {
            throw new OrbRushException("Missing port after --port");
          }
          tcpPort = Integer.parseInt(args[++index]);
        }
        case "--join" -> {
          if (index + 1 >= args.length) {
            throw new OrbRushException("Missing host:port after --join");
          }
          joinTarget = args[++index];
        }
        case "--name" -> {
          if (index + 1 >= args.length) {
            throw new OrbRushException("Missing player name after --name");
          }
          playerName = args[++index];
        }
        default -> throw new OrbRushException("Unknown option: " + arg);
      }
    }

    if (demo) {
      runDemo();
      return;
    }

    if (host) {
      try (GameServer server =
          new GameServer(
              tcpPort,
              tcpPort + 1,
              System.nanoTime(),
              GameWorld.TOTAL_MATCH_TICKS,
              NetSim.passThrough());
          GameClient localClient =
              new GameClient("127.0.0.1", server.tcpPort(), playerName, NetSim.passThrough())) {
        System.out.println("Hosting Orb Rush on TCP=" + server.tcpPort() + " UDP=" + server.udpPort());
        SwingUtilities.invokeLater(() -> new ArenaFrame(localClient, true).setVisible(true));
        Thread.sleep(600_000L);
      } catch (InterruptedException ex) {
        Thread.currentThread().interrupt();
      }
      return;
    }

    if (joinTarget != null) {
      String[] parts = joinTarget.split(":");
      String targetHost = parts[0];
      int targetPort = parts.length > 1 ? Integer.parseInt(parts[1]) : tcpPort;
      GameClient client =
          new GameClient(targetHost, targetPort, playerName, NetSim.passThrough());
      SwingUtilities.invokeLater(() -> new ArenaFrame(client, false).setVisible(true));
      return;
    }

    printUsage();
  }

  private static void runDemo() {
    try (NetSim netSim = new NetSim(25, 5, 0.05, new java.util.Random(7L));
        GameServer server = new GameServer(0, 0, 42L, 35, 10, netSim);
        GameClient p1 = new GameClient("127.0.0.1", server.tcpPort(), "Alpha", netSim);
        GameClient p2 = new GameClient("127.0.0.1", server.tcpPort(), "Beta", netSim);
        GameClient p3 = new GameClient("127.0.0.1", server.tcpPort(), "Gamma", netSim)) {
      p1.sendReady();
      p2.sendReady();
      p3.sendReady();
      Thread.sleep(50L);
      server.startMatchNow();
      for (int tick = 0; tick < 20; tick++) {
        p1.sendInput(GameWorld.INPUT_RIGHT);
        p2.sendInput(GameWorld.INPUT_LEFT);
        p3.sendInput(GameWorld.INPUT_DOWN);
        Thread.sleep(25L);
      }
      long deadline = System.currentTimeMillis() + 3000L;
      while (!p1.isMatchEnded() && System.currentTimeMillis() < deadline) {
        Thread.sleep(20L);
      }
      Protocol.SnapshotPacket endSnap = server.currentSnapshot();
      System.out.printf(
          Locale.ROOT,
          "OrbRush Demo Phase=%s ServerTick=%d Players=%d P1SnapshotAck=%d Hash=%x%n",
          endSnap.phase(),
          endSnap.serverTick(),
          endSnap.players().size(),
          endSnap.players().get(0).lastAckSeq(),
          new GameWorld(42L, 35).stateHash());
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new OrbRushException("Demo interrupted", ex);
    }
  }

  private static void printUsage() {
    System.out.println(
        """
        Usage: java -jar orb-rush-lan-game-1.0.0.jar [options]
          --host              Host Orb Rush TCP/UDP server + local Swing client
          --join <ip:port>    Join an existing LAN host
          --port <num>        TCP lobby port (default: 6500)
          --name <player>     Display name in lobby
          --demo              Run 3-client simulated LAN match over lossy NetSim
          -h, --help          Show help
        """);
  }
}
