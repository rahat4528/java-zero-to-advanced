package dev.javaprojects.ideplugin.host;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.javaprojects.ideplugin.api.HostApi;
import java.io.IOException;
import java.util.List;
import java.util.stream.StreamSupport;

/**
 * Validated metadata descriptor parsed from {@code plugin.json} inside each plugin JAR cleanly.
 */
public record PluginManifest(
    String id,
    String name,
    String version,
    int minHostVersion,
    int apiVersion,
    List<String> permissions) {
  private static final ObjectMapper MAPPER = new ObjectMapper();

  /** Creates an immutable defensive copy of permissions. */
  public PluginManifest {
    permissions = permissions == null ? List.of() : List.copyOf(permissions);
  }

  /** Parses and validates {@code plugin.json} against host API & version constraints cleanly. */
  public static PluginManifest parseAndValidate(String json) {
    if (json == null || json.isBlank()) {
      throw new PluginException("Empty plugin.json manifest");
    }
    try {
      JsonNode root = MAPPER.readTree(json);
      if (root == null || !root.isObject()) {
        throw new PluginException("plugin.json root must be a JSON object");
      }
      String id = reqText(root, "id");
      String name = reqText(root, "name");
      String version = reqText(root, "version");
      int minHost = reqPositiveInt(root, "min_host_version");
      int apiVer = reqPositiveInt(root, "api_version");

      if (apiVer != HostApi.API_VERSION) {
        throw new PluginException(
            "Incompatible plugin api_version " + apiVer + " (host expects "
                + HostApi.API_VERSION + ") for " + id);
      }
      if (minHost > HostApi.HOST_VERSION) {
        throw new PluginException(
            "Plugin '" + id + "' requires host version " + minHost
                + ", current is " + HostApi.HOST_VERSION);
      }

      JsonNode permNode = root.get("permissions");
      if (permNode == null || !permNode.isArray()) {
        throw new PluginException("Missing permissions array in plugin.json for " + id);
      }
      List<String> perms =
          StreamSupport.stream(permNode.spliterator(), false)
              .filter(JsonNode::isTextual)
              .map(JsonNode::asText)
              .toList();
      return new PluginManifest(id, name, version, minHost, apiVer, perms);
    } catch (IOException ex) {
      throw new PluginException("Malformed plugin.json: " + ex.getMessage(), ex);
    }
  }

  private static String reqText(JsonNode root, String field) {
    JsonNode node = root.get(field);
    if (node == null || !node.isTextual() || node.asText().isBlank()) {
      throw new PluginException("Missing or blank required manifest field: " + field);
    }
    return node.asText().trim();
  }

  private static int reqPositiveInt(JsonNode root, String field) {
    JsonNode node = root.get(field);
    if (node == null || !node.isIntegralNumber() || node.asInt() < 1) {
      throw new PluginException("Manifest field '" + field + "' must be positive integer");
    }
    return node.asInt();
  }
}
