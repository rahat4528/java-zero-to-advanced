package dev.javaprojects.groupchat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Scanner;
import java.util.concurrent.CountDownLatch;

/** CLI entry point launching either the TCP chat server or interactive chat client. */
public final class Main {
  private Main() {}

  /** Supports {@code --server} and {@code --client} modes (defaults to usage help). */
  public static void main(String[] args) {
    if (args.length == 0) {
      printUsage();
      return;
    }

    boolean serverMode = false;
    boolean clientMode = false;
    boolean lanBind = false;
    String host = "127.0.0.1";
    int port = 5555;
    String nick = "user";
    Path logPath = Path.of("server.log");

    for (int i = 0; i < args.length; i++) {
      switch (args[i]) {
        case "--server" -> serverMode = true;
        case "--client" -> clientMode = true;
        case "--lan" -> lanBind = true;
        case "--host" -> host = args[++i];
        case "--port" -> port = Integer.parseInt(args[++i]);
        case "--nick" -> nick = args[++i];
        case "--log" -> logPath = Path.of(args[++i]);
        case "--help", "-h" -> {
          printUsage();
          return;
        }
        default -> {
          System.err.println("Unknown flag: " + args[i]);
          System.exit(1);
          return;
        }
      }
    }

    if (serverMode == clientMode) {
      System.err.println("Specify exactly one of --server or --client");
      printUsage();
      System.exit(1);
      return;
    }

    try {
      if (serverMode) {
        runServer(port, logPath, lanBind);
      } else {
        runClient(host, port, nick);
      }
    } catch (IOException | ChatException ex) {
      System.err.println("Chat error: " + ex.getMessage());
      System.exit(1);
    }
  }

  private static void runServer(int port, Path logPath, boolean lanBind) throws IOException {
    try (ChatServer server =
        lanBind
            ? ChatServer.bindAllInterfaces(port, logPath)
            : new ChatServer(port, logPath)) {
      server.start();
      System.out.println("Chat server listening on port " + server.localPort());
      CountDownLatch latch = new CountDownLatch(1);
      Runtime.getRuntime().addShutdownHook(new Thread(latch::countDown, "chat-shutdown-hook"));
      try {
        latch.await();
      } catch (InterruptedException ex) {
        Thread.currentThread().interrupt();
      }
    }
  }

  private static void runClient(String host, int port, String nick) throws IOException {
    try (ChatClient client =
            ChatClient.connect(
                host,
                port,
                nick,
                msg ->
                    System.out.printf(
                        "[%s] %s: %s%n", msg.type(), msg.from(), msg.text()));
        Scanner scanner = new Scanner(System.in, StandardCharsets.UTF_8)) {
      System.out.println(
          "Connected as " + client.nickname() + ". Commands: /w, /list, /nick, /quit");
      while (scanner.hasNextLine()) {
        String line = scanner.nextLine();
        if ("/quit".equals(line.trim())) {
          client.sendCommandOrMessage("/quit");
          break;
        }
        try {
          client.sendCommandOrMessage(line);
        } catch (ChatException ex) {
          System.err.println("Command error: " + ex.getMessage());
        }
      }
    }
  }

  private static void printUsage() {
    System.out.println(
        """
        Usage:
          group-chat --server [--port 5555] [--log server.log] [--lan]
          group-chat --client [--host 127.0.0.1] [--port 5555] --nick <name>
        """);
  }
}
