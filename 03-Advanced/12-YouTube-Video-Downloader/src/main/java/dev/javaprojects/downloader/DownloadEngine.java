package dev.javaprojects.downloader;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;

/** Resumable, segmented HTTP(S) Range download engine with backoff+jitter and SHA-256 quarantine. */
public final class DownloadEngine {

  /** Callback observing cumulative download progress updates. */
  @FunctionalInterface
  public interface ProgressListener {
    void onProgress(long downloadedBytes, long totalBytes);
  }

  /** Transfer parameters for a single download job. */
  public record DownloadRequest(
      URI uri, Path outputDir, String overrideFilename, int segments, String expectedSha256) {
    /** Validates non-null URI, destination directory, and segment parallelism. */
    public DownloadRequest {
      Objects.requireNonNull(uri, "uri");
      Objects.requireNonNull(outputDir, "outputDir");
      if (segments < 1) {
        throw new DownloadException(2, "segments must be at least 1");
      }
    }
  }

  /** Completed download artifact summary. */
  public record DownloadOutcome(
      Path targetFile,
      long bytesDownloaded,
      boolean resumed,
      boolean segmented,
      String sha256Hex) {}

  private static final int READ_BUF_BYTES = 16_384;
  private static final long MIN_SEGMENTED_BYTES = 1024L;

  private final HttpClient client;
  private final SourceResolver resolver;
  private final RetryPolicy retryPolicy;

  /** Constructs a download engine with explicit HTTP client, URL resolver, and retry policy. */
  public DownloadEngine(HttpClient client, SourceResolver resolver, RetryPolicy retryPolicy) {
    this.client = Objects.requireNonNull(client, "client");
    this.resolver = Objects.requireNonNull(resolver, "resolver");
    this.retryPolicy = Objects.requireNonNull(retryPolicy, "retryPolicy");
  }

  /** Creates a default HTTP/1.1+2 engine honoring standard redirects and connection timeouts. */
  public static HttpClient defaultHttpClient() {
    return HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(15))
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build();
  }

  /**
   * Executes a single-stream or segmented resumable HTTP download using {@code .part} /
   * {@code .part.meta} checkpointing and {@code .failed} quarantine upon SHA-256 mismatch.
   */
  public DownloadOutcome download(
      DownloadRequest request, AtomicBoolean cancelFlag, ProgressListener listener) {
    Objects.requireNonNull(request, "request");
    Objects.requireNonNull(cancelFlag, "cancelFlag");
    Objects.requireNonNull(listener, "listener");

    try {
      Files.createDirectories(request.outputDir());
      SourceResolver.ResolvedSource resolved = resolver.resolve(request.uri());
      String name =
          SafeFilename.sanitize(
              request.overrideFilename() != null && !request.overrideFilename().isBlank()
                  ? request.overrideFilename()
                  : resolved.suggestedFilename());
      Path finalFile = request.outputDir().resolve(name);
      Path partFile = request.outputDir().resolve(name + ".part");
      Path metaFile = request.outputDir().resolve(name + ".part.meta");
      Path failedFile = request.outputDir().resolve(name + ".failed");

      LoadedState loaded = prepareState(request, resolved, partFile, metaFile);
      PartMetadata meta = loaded.meta();
      boolean segmented = meta.segments().size() > 1;
      List<PartMetadata.SegmentState> workingSegments = new ArrayList<>(meta.segments());
      ReentrantLock metaLock = new ReentrantLock();

      if (meta.totalBytes() > 0 && segmented) {
        try (FileChannel preAlloc =
            FileChannel.open(
                partFile,
                StandardOpenOption.CREATE,
                StandardOpenOption.WRITE,
                StandardOpenOption.READ)) {
          preAlloc.truncate(meta.totalBytes());
        }
      }

      if (segmented) {
        ExecutorService pool =
            Executors.newFixedThreadPool(
                Math.min(workingSegments.size(), 8),
                r -> {
                  Thread t = new Thread(r, "dl-segment-worker");
                  t.setDaemon(true);
                  return t;
                });
        try {
          List<Future<Void>> futures = new ArrayList<>();
          for (int i = 0; i < workingSegments.size(); i++) {
            final int idx = i;
            if (workingSegments.get(idx).done()) {
              continue;
            }
            Callable<Void> task =
                () -> {
                  transferSegmentWithRetry(
                      resolved,
                      partFile,
                      metaFile,
                      workingSegments,
                      idx,
                      metaLock,
                      cancelFlag,
                      listener,
                      meta.totalBytes());
                  return null;
                };
            futures.add(pool.submit(task));
          }
          for (Future<Void> f : futures) {
            f.get();
          }
        } catch (ExecutionException ex) {
          Throwable cause = ex.getCause();
          if (cause instanceof DownloadException de) {
            throw de;
          }
          throw new DownloadException(1, "Segmented download failed", cause);
        } finally {
          pool.shutdownNow();
        }
      } else {
        transferSegmentWithRetry(
            resolved,
            partFile,
            metaFile,
            workingSegments,
            0,
            metaLock,
            cancelFlag,
            listener,
            meta.totalBytes());
      }

      String actualSha = computeSha256(partFile);
      String expectedSha = request.expectedSha256();
      if (expectedSha != null && !expectedSha.isBlank()) {
        if (!actualSha.equalsIgnoreCase(expectedSha.trim())) {
          Files.move(partFile, failedFile, StandardCopyOption.REPLACE_EXISTING);
          Files.deleteIfExists(metaFile);
          throw new DownloadException(
              1,
              "SHA-256 mismatch (expected "
                  + expectedSha.trim()
                  + ", got "
                  + actualSha
                  + "). Saved corrupt file to "
                  + failedFile.getFileName());
        }
      }

      Files.move(partFile, finalFile, StandardCopyOption.REPLACE_EXISTING);
      Files.deleteIfExists(metaFile);
      long finalSize = Files.size(finalFile);
      listener.onProgress(finalSize, meta.totalBytes() > 0 ? meta.totalBytes() : finalSize);
      return new DownloadOutcome(finalFile, finalSize, loaded.resumed(), segmented, actualSha);
    } catch (DownloadException ex) {
      throw ex;
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new DownloadException(1, "Download interrupted cleanly.");
    } catch (IOException ex) {
      throw new DownloadException(1, "Download I/O failure: " + ex.getMessage(), ex);
    }
  }

  private void transferSegmentWithRetry(
      SourceResolver.ResolvedSource resolved,
      Path partFile,
      Path metaFile,
      List<PartMetadata.SegmentState> segments,
      int index,
      ReentrantLock metaLock,
      AtomicBoolean cancelFlag,
      ProgressListener listener,
      long totalBytes)
      throws IOException, InterruptedException {
    IOException lastIo = null;
    for (int attempt = 1; attempt <= retryPolicy.maxAttempts(); attempt++) {
      if (cancelFlag.get()) {
        throw new DownloadException(1, "Download paused/cancelled.");
      }
      PartMetadata.SegmentState seg;
      metaLock.lock();
      try {
        seg = segments.get(index);
      } finally {
        metaLock.unlock();
      }
      if (seg.done()) {
        return;
      }

      try {
        executeSingleAttempt(
            resolved, partFile, metaFile, segments, index, metaLock, cancelFlag, listener,
            totalBytes, seg);
        return;
      } catch (IOException ex) {
        lastIo = ex;
      } catch (DownloadException ex) {
        if (attempt >= retryPolicy.maxAttempts() || cancelFlag.get()) {
          throw ex;
        }
        lastIo = new IOException(ex.getMessage(), ex);
      }

      if (attempt < retryPolicy.maxAttempts()) {
        long delay = retryPolicy.computeDelayMs(attempt);
        if (delay > 0L) {
          Thread.sleep(delay);
        }
      }
    }
    throw new DownloadException(
        1,
        "Exhausted " + retryPolicy.maxAttempts() + " retry attempts for segment " + index,
        lastIo);
  }

  private void executeSingleAttempt(
      SourceResolver.ResolvedSource resolved,
      Path partFile,
      Path metaFile,
      List<PartMetadata.SegmentState> segments,
      int index,
      ReentrantLock metaLock,
      AtomicBoolean cancelFlag,
      ProgressListener listener,
      long totalBytes,
      PartMetadata.SegmentState seg)
      throws IOException, InterruptedException {
    boolean useRange = resolved.acceptRanges() && seg.endInclusive() >= seg.nextOffset();
    HttpRequest.Builder reqBuilder =
        HttpRequest.newBuilder(resolved.uri()).GET().timeout(Duration.ofSeconds(30));
    if (useRange) {
      reqBuilder.header("Range", "bytes=" + seg.nextOffset() + "-" + seg.endInclusive());
    } else if (seg.nextOffset() > 0 && resolved.contentLength() < 0) {
      // Unknown length server cannot resume without Accept-Ranges; restart from 0
      metaLock.lock();
      try {
        segments.set(index, new PartMetadata.SegmentState(index, 0L, -1L, 0L, false));
      } finally {
        metaLock.unlock();
      }
    }

    HttpResponse<InputStream> resp =
        client.send(reqBuilder.build(), HttpResponse.BodyHandlers.ofInputStream());
    int status = resp.statusCode();
    if (status == 429 || status >= 500) {
      resp.body().close();
      throw new DownloadException(1, "Transient HTTP status " + status);
    }
    if (status >= 400) {
      resp.body().close();
      throw new DownloadException(1, "HTTP client failure status " + status);
    }

    long writePos = seg.nextOffset();
    if (useRange && status == 200) {
      if (segments.size() > 1) {
        resp.body().close();
        throw new DownloadException(1, "Server ignored Range header with 200 OK during segmented transfer");
      }
      // Single-stream fallback: server ignored Range and restarted from byte 0.
      writePos = 0L;
    }

    byte[] buf = new byte[READ_BUF_BYTES];
    try (InputStream body = resp.body();
        FileChannel channel =
            FileChannel.open(
                partFile,
                StandardOpenOption.CREATE,
                StandardOpenOption.WRITE,
                StandardOpenOption.READ)) {
      int n;
      while ((n = body.read(buf)) != -1) {
        if (cancelFlag.get()) {
          checkpointSegment(
              resolved, metaFile, segments, index, writePos, false, metaLock, listener, totalBytes);
          throw new DownloadException(1, "Download paused/cancelled.");
        }
        ByteBuffer bb = ByteBuffer.wrap(buf, 0, n);
        while (bb.hasRemaining()) {
          channel.write(bb, writePos);
        }
        writePos += n;
        checkpointSegment(
            resolved, metaFile, segments, index, writePos, false, metaLock, listener, totalBytes);
      }
      checkpointSegment(
          resolved, metaFile, segments, index, writePos, true, metaLock, listener, totalBytes);
    }
  }

  private static void checkpointSegment(
      SourceResolver.ResolvedSource resolved,
      Path metaFile,
      List<PartMetadata.SegmentState> segments,
      int index,
      long nextOffset,
      boolean done,
      ReentrantLock metaLock,
      ProgressListener listener,
      long totalBytes)
      throws IOException {
    PartMetadata snapshot;
    metaLock.lock();
    try {
      PartMetadata.SegmentState prev = segments.get(index);
      segments.set(
          index,
          new PartMetadata.SegmentState(
              index, prev.startInclusive(), prev.endInclusive(), nextOffset, done));
      snapshot =
          new PartMetadata(
              resolved.uri().toString(),
              resolved.etag(),
              resolved.lastModified(),
              totalBytes,
              resolved.acceptRanges(),
              "",
              segments);
      snapshot.save(metaFile);
    } finally {
      metaLock.unlock();
    }
    listener.onProgress(snapshot.totalDownloadedBytes(), totalBytes);
  }

  private LoadedState prepareState(
      DownloadRequest request,
      SourceResolver.ResolvedSource resolved,
      Path partFile,
      Path metaFile)
      throws IOException {
    if (Files.isRegularFile(partFile) && Files.isRegularFile(metaFile)) {
      try {
        PartMetadata existing = PartMetadata.load(metaFile);
        boolean sameUrl = existing.url().equals(resolved.uri().toString());
        boolean sameSize = existing.totalBytes() == resolved.contentLength();
        boolean sameEtag =
            resolved.etag().isEmpty() || resolved.etag().equals(existing.etag());
        boolean sameLastMod =
            resolved.lastModified().isEmpty()
                || resolved.lastModified().equals(existing.lastModified());
        if (sameUrl && sameSize && sameEtag && sameLastMod && !existing.segments().isEmpty()) {
          return new LoadedState(existing, true);
        }
      } catch (IOException ignored) {
        // Corrupt metadata resets cleanly from byte 0.
      }
      Files.deleteIfExists(partFile);
      Files.deleteIfExists(metaFile);
    }

    long total = resolved.contentLength();
    int desiredSegments =
        resolved.acceptRanges() && total >= MIN_SEGMENTED_BYTES ? Math.min(request.segments(), 8) : 1;
    List<PartMetadata.SegmentState> initialSegments = new ArrayList<>(desiredSegments);
    if (desiredSegments == 1) {
      initialSegments.add(new PartMetadata.SegmentState(0, 0L, total > 0 ? total - 1L : -1L, 0L, false));
    } else {
      long sliceSize = total / desiredSegments;
      long cursor = 0L;
      for (int i = 0; i < desiredSegments; i++) {
        long end = (i == desiredSegments - 1) ? total - 1L : cursor + sliceSize - 1L;
        initialSegments.add(new PartMetadata.SegmentState(i, cursor, end, cursor, false));
        cursor = end + 1L;
      }
    }

    PartMetadata fresh =
        new PartMetadata(
            resolved.uri().toString(),
            resolved.etag(),
            resolved.lastModified(),
            total,
            resolved.acceptRanges(),
            request.expectedSha256() == null ? "" : request.expectedSha256(),
            initialSegments);
    fresh.save(metaFile);
    return new LoadedState(fresh, false);
  }

  private static String computeSha256(Path file) throws IOException {
    try {
      MessageDigest md = MessageDigest.getInstance("SHA-256");
      byte[] buf = new byte[READ_BUF_BYTES];
      try (InputStream in = Files.newInputStream(file)) {
        int n;
        while ((n = in.read(buf)) != -1) {
          md.update(buf, 0, n);
        }
      }
      return HexFormat.of().formatHex(md.digest());
    } catch (NoSuchAlgorithmException ex) {
      throw new DownloadException(1, "SHA-256 unavailable", ex);
    }
  }

  private record LoadedState(PartMetadata meta, boolean resumed) {}
}
