package dev.javaprojects.downloader;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Resolves direct authorized HTTP/HTTPS download metadata cleanly while refusing DRM/restricted links. */
public interface SourceResolver {

  /** Resolved HTTP download descriptor derived from target headers. */
  record ResolvedSource(
      URI uri,
      String suggestedFilename,
      long contentLength,
      boolean acceptRanges,
      String etag,
      String lastModified) {}

  /** Inspects a candidate URL and extracts size, range support, validators, and safe filename. */
  ResolvedSource resolve(URI uri) throws IOException, InterruptedException;

  /** Standard HTTP {@code HEAD} resolver rejecting unsupported schemes and encrypted DRM streams. */
  final class HttpSourceResolver implements SourceResolver {
    private static final Pattern DISPOSITION_FILE =
        Pattern.compile("filename\\s*=\\s*\"?([^\";]+)\"?", Pattern.CASE_INSENSITIVE);

    private final HttpClient client;

    /** Creates an HTTP(S) resolver with explicit per-request timeout. */
    public HttpSourceResolver(HttpClient client) {
      this.client = Objects.requireNonNull(client, "client");
    }

    @Override
    public ResolvedSource resolve(URI uri) throws IOException, InterruptedException {
      Objects.requireNonNull(uri, "uri");
      String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
      if (!"http".equals(scheme) && !"https".equals(scheme)) {
        throw new DownloadException(2, "Only http:// and https:// URLs are supported: " + uri);
      }
      String lowerUrl = uri.toString().toLowerCase(Locale.ROOT);
      if (lowerUrl.contains("widevine") || lowerUrl.contains("fairplay")
          || lowerUrl.contains("playready") || lowerUrl.endsWith(".mpd")
          || lowerUrl.endsWith(".m3u8")) {
        throw new DownloadException(
            1,
            "Protected/DRM or segmented manifest URL refused. "
                + "This tool downloads only direct authorized unencrypted files.");
      }

      HttpRequest headReq =
          HttpRequest.newBuilder(uri)
              .method("HEAD", HttpRequest.BodyPublishers.noBody())
              .timeout(Duration.ofSeconds(15))
              .build();
      HttpResponse<Void> resp = client.send(headReq, HttpResponse.BodyHandlers.discarding());
      int code = resp.statusCode();
      if (code >= 400 && code != 405) {
        throw new DownloadException(1, "HEAD failed with HTTP " + code + " for " + uri);
      }

      HttpHeaders headers = resp.headers();
      long contentLength = headers.firstValueAsLong("Content-Length").orElse(-1L);
      String acceptRanges =
          headers.firstValue("Accept-Ranges").orElse("").toLowerCase(Locale.ROOT);
      boolean rangesSupported = acceptRanges.contains("bytes") && contentLength > 0;
      String etag = headers.firstValue("ETag").orElse("");
      String lastMod = headers.firstValue("Last-Modified").orElse("");
      String rawFilename = extractFilename(uri, headers.firstValue("Content-Disposition").orElse(""));
      return new ResolvedSource(
          uri, SafeFilename.sanitize(rawFilename), contentLength, rangesSupported, etag, lastMod);
    }

    private static String extractFilename(URI uri, String contentDisposition) {
      if (!contentDisposition.isBlank()) {
        Matcher m = DISPOSITION_FILE.matcher(contentDisposition);
        if (m.find()) {
          return m.group(1).trim();
        }
      }
      String path = uri.getPath();
      if (path != null && !path.isBlank() && !"/".equals(path)) {
        int slash = path.lastIndexOf('/');
        String candidate = slash >= 0 ? path.substring(slash + 1) : path;
        if (!candidate.isBlank()) {
          return candidate;
        }
      }
      return "download.bin";
    }
  }
}
