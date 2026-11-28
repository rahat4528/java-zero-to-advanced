package dev.javaprojects.autoscheduler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Deterministic tests for Feb 29 cron, 2-connection atomic claim race, lease recovery, webhook. */
final class AutoSchedulerTest {

  private static final class MutableClock extends Clock {
    private Instant now;

    MutableClock(Instant initial) {
      this.now = initial;
    }

    void advance(Duration d) {
      this.now = this.now.plus(d);
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return now;
    }
  }

  @Test
  void cronLiteSupportsStepsAndFeb29LeapYearRollover() {
    CronSchedule leapCron = CronSchedule.parse("0 9 29 2 *");
    ZonedDateTime after2024Leap = ZonedDateTime.of(2024, 3, 1, 0, 0, 0, 0, ZoneOffset.UTC);
    ZonedDateTime nextLeap = leapCron.nextAfter(after2024Leap);
    assertEquals(ZonedDateTime.of(2028, 2, 29, 9, 0, 0, 0, ZoneOffset.UTC), nextLeap);

    CronSchedule everyFifteen = CronSchedule.parse("*/15 * * * *");
    ZonedDateTime t0 = ZonedDateTime.of(2026, 6, 1, 10, 5, 0, 0, ZoneOffset.UTC);
    assertEquals(ZonedDateTime.of(2026, 6, 1, 10, 15, 0, 0, ZoneOffset.UTC), everyFifteen.nextAfter(t0));
  }

  @Test
  void twoSeparateSqliteConnectionsClaimDuePostsAtomicallyWithoutDuplicates(@TempDir Path tempDir)
      throws Exception {
    Path dbPath = tempDir.resolve("race.db");
    PostRepository repoA = new PostRepository(dbPath);
    PostRepository repoB = new PostRepository(dbPath);
    Instant due = Instant.parse("2026-06-01T12:00:00Z");

    int count = 40;
    for (int i = 0; i < count; i++) {
      repoA.schedulePost(
          "Post #" + i, "Body", "mock", null, MissedPolicy.RUN_ONCE_IMMEDIATELY, 60L, due, 1);
    }

    Set<Long> claimedA = Collections.synchronizedSet(new HashSet<>());
    Set<Long> claimedB = Collections.synchronizedSet(new HashSet<>());
    CountDownLatch startGate = new CountDownLatch(1);
    ExecutorService pool = Executors.newFixedThreadPool(2);

    Future<?> f1 =
        pool.submit(
            () -> {
              startGate.await();
              PostRepository.ScheduledPost p;
              while ((p = repoA.claimNextDue("worker-A", due)) != null) {
                claimedA.add(p.id());
              }
              return null;
            });
    Future<?> f2 =
        pool.submit(
            () -> {
              startGate.await();
              PostRepository.ScheduledPost p;
              while ((p = repoB.claimNextDue("worker-B", due)) != null) {
                claimedB.add(p.id());
              }
              return null;
            });

    startGate.countDown();
    f1.get();
    f2.get();
    pool.shutdown();

    Set<Long> union = new HashSet<>(claimedA);
    union.addAll(claimedB);
    assertEquals(count, union.size(), "Every scheduled post must be claimed once");
    assertEquals(count, claimedA.size() + claimedB.size(), "Zero duplicate claims permitted");
  }

  @Test
  void staleLeaseRecoveryGracePolicyAndSignedWebhookAndFileChannel(@TempDir Path tempDir)
      throws Exception {
    MutableClock clock = new MutableClock(Instant.parse("2026-07-01T10:00:00Z"));
    PostRepository repo = new PostRepository(tempDir.resolve("sched.db"));

    // Local webhook server verifying X-Signature-256 HMAC header
    String webhookSecret = "unit-test-hmac-secret";
    AtomicReference<String> receivedSig = new AtomicReference<>();
    AtomicReference<byte[]> receivedBody = new AtomicReference<>();
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/hook",
        ex -> {
          receivedSig.set(ex.getRequestHeaders().getFirst("X-Signature-256"));
          receivedBody.set(ex.getRequestBody().readAllBytes());
          byte[] ok = "ok".getBytes(StandardCharsets.UTF_8);
          ex.sendResponseHeaders(200, ok.length);
          try (OutputStream os = ex.getResponseBody()) {
            os.write(ok);
          }
        });
    server.start();

    try {
      PublishChannel.MockChannel mock = new PublishChannel.MockChannel("mock");
      PublishChannel.FileChannel fileChan =
          new PublishChannel.FileChannel("file", tempDir.resolve("out"));
      PublishChannel.WebhookChannel hookChan =
          new PublishChannel.WebhookChannel(
              "webhook",
              URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/hook"),
              webhookSecret);

      // 1) Stuck PROCESSING job recovered after stale lease
      long stuckId =
          repo.schedulePost(
              "Crash Recovery Post",
              "Hello",
              "file",
              null,
              MissedPolicy.RUN_ONCE_IMMEDIATELY,
              300L,
              clock.instant(),
              2);
      repo.simulateStuckProcessing(stuckId, clock.instant().minus(Duration.ofMinutes(10)));

      // 2) Missed grace window cron skipped cleanly
      long skipId =
          repo.schedulePost(
              "Hourly Skipped Post",
              "Skip",
              "mock",
              "0 * * * *",
              MissedPolicy.SKIP_TO_NEXT,
              60L,
              clock.instant().minus(Duration.ofMinutes(20)),
              2);

      // 3) Due webhook post
      long hookId =
          repo.schedulePost(
              "Webhook Post",
              "Signed Payload",
              "webhook",
              null,
              MissedPolicy.RUN_ONCE_IMMEDIATELY,
              300L,
              clock.instant(),
              2);

      try (SchedulerEngine engine =
          new SchedulerEngine(
              "main-worker",
              repo,
              Map.of("mock", mock, "file", fileChan, "webhook", hookChan),
              clock,
              Duration.ofMinutes(5))) {
        int handled = engine.runTick();
        assertEquals(3, handled);

        assertEquals(PostRepository.PostStatus.PUBLISHED, repo.getStatus(stuckId));
        assertEquals(PostRepository.PostStatus.PUBLISHED, repo.getStatus(hookId));
        assertEquals(PostRepository.PostStatus.PENDING, repo.getStatus(skipId));
        assertTrue(mock.publishedEntries().isEmpty());
        assertEquals(1L, Files.list(tempDir.resolve("out")).count());

        String expectedSig =
            PublishChannel.WebhookChannel.signPayload(
                webhookSecret.getBytes(StandardCharsets.UTF_8), receivedBody.get());
        assertEquals(expectedSig, receivedSig.get());
      }
    } finally {
      server.stop(0);
    }
  }
}
