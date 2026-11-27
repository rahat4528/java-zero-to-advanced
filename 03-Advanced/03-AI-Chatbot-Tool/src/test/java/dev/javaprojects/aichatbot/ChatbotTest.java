package dev.javaprojects.aichatbot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ChatbotTest {
  @Test
  void sseParserReconstructsEventsSplitAcrossArbitraryChunkBoundaries() {
    SseParser parser = new SseParser();
    List<String> deltas = new ArrayList<>();

    String[] chunks = {
      "dat",
      "a: {\"choices\":[{\"de",
      "lta\":{\"content\":\"Hel\"}}]}\n\n",
      ": keepalive comment\n",
      "data: {\"choices\":[{\"delta\":{\"content\":\"lo, ",
      "world!\"}}]}\r\n\r\ndata: [DO",
      "NE]\n\n"
    };
    for (String chunk : chunks) {
      parser.feedChunk(chunk, deltas::add);
    }
    parser.finish(deltas::add);

    assertEquals(List.of("Hel", "lo, world!"), deltas);
    assertEquals("Hello, world!", parser.accumulatedContent());
    assertTrue(parser.isDone());
  }

  @Test
  void contextTrimmingAlwaysKeepsSystemPromptAndLatestUserTurn() {
    Conversation convo = new Conversation("gpt-4o-mini", "System Rule");
    convo.addUserMessage("oldest user question that should be evicted");
    convo.addAssistantMessage("oldest assistant answer that should also be evicted");
    convo.addUserMessage("latest critical user turn");

    // Budget tightly fits ~2 messages -> intermediate turns pruned, system + latest remain
    List<Conversation.ChatMessage> window = convo.buildPromptWindow(32);
    assertEquals(2, window.size());
    assertEquals("system", window.get(0).role());
    assertEquals("System Rule", window.get(0).content());
    assertEquals("user", window.get(1).role());
    assertEquals("latest critical user turn", window.get(1).content());
  }

  @Test
  void retryWithRetryAfterHonoredAndApiKeyNeverAppearsInLogs() {
    String secretKey = "sk-super-secret-value-987654321";
    Config cfg =
        new Config(secretKey, "https://api.example.test/v1", "test-model", 1024, 15, 3);

    HttpTransport.FakeHttpTransport fakeHttp =
        new HttpTransport.FakeHttpTransport()
            .enqueue(
                new HttpTransport.StreamingResponse(
                    429,
                    Map.of("retry-after", "3"),
                    Stream.empty(),
                    "rate limit hit for Authorization: Bearer " + secretKey))
            .enqueue(
                new HttpTransport.StreamingResponse(
                    500, Map.of(), Stream.empty(), "upstream error"))
            .enqueue(
                new HttpTransport.StreamingResponse(
                    200,
                    Map.of(),
                    Stream.of(
                        "data: {\"choices\":[{\"delta\":{\"content\":\"Ok!\"}}]}",
                        "",
                        "data: [DONE]",
                        ""),
                    ""));

    List<String> logLines = new ArrayList<>();
    List<Long> recordedSleeps = new ArrayList<>();
    ChatBackend.HttpChatBackend backend =
        new ChatBackend.HttpChatBackend(cfg, fakeHttp, logLines::add, recordedSleeps::add);

    List<Conversation.ChatMessage> msgs =
        List.of(new Conversation.ChatMessage("user", "Say ok"));
    StringBuilder streamed = new StringBuilder();
    String full = backend.streamChat(msgs, "test-model", streamed::append);

    assertEquals("Ok!", full);
    assertEquals("Ok!", streamed.toString());
    assertEquals(List.of(3000L, 1000L), recordedSleeps);

    // Assert request JSON structure and strict API key redaction in ALL logs
    assertEquals(3, fakeHttp.capturedBodies().size());
    assertTrue(fakeHttp.capturedBodies().get(0).contains("\"model\":\"test-model\""));
    assertTrue(fakeHttp.capturedBodies().get(0).contains("\"stream\":true"));
    assertTrue(fakeHttp.capturedBodies().get(0).contains("\"Say ok\""));
    for (String logLine : logLines) {
      assertFalse(logLine.contains(secretKey), "API key leaked into logs: " + logLine);
    }
    assertTrue(logLines.stream().anyMatch(line -> line.contains("***REDACTED***")));
  }

  @Test
  void missingApiKeySelectsMockBackendWithVisibleNoticeAndReplCommandsWork(@TempDir Path tempDir)
      throws Exception {
    Config envCfg = Config.fromEnvMap(Map.of());
    assertTrue(envCfg.isMockMode());

    ChatBackend backend = new ChatBackend.MockChatBackend();
    assertEquals("MOCK", backend.modeName());
    Conversation convo = new Conversation(envCfg.model(), "Initial sys");
    StringWriter outBuf = new StringWriter();
    PrintWriter out = new PrintWriter(outBuf);
    CommandProcessor processor = new CommandProcessor(envCfg, convo, backend, out);

    Path transcriptFile = tempDir.resolve("saved.json");
    String commands =
        String.format(
            """
            /system Updated sys
            /model custom-mock
            First prompt
            /retry
            /tokens
            /save %s
            /new
            /load %s
            /exit
            """,
            transcriptFile,
            transcriptFile);
    processor.runRepl(new BufferedReader(new StringReader(commands)));

    String output = outBuf.toString();
    assertTrue(output.contains("MOCK mode"));
    assertTrue(output.contains("[MOCK:custom-mock]"));
    assertTrue(output.contains("Context window estimate:"));
    assertEquals("Updated sys", convo.systemPrompt());
    assertEquals("custom-mock", convo.model());
    assertEquals(2, convo.history().size());
  }
}
