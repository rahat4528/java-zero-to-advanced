package dev.javaprojects.resumebuilder;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Renders self-contained HTML resumes using one of three built-in templates ({@code classic},
 * {@code modern}, {@code compact}) with strict HTML escaping on every profile value.
 */
public final class HtmlRenderer implements Renderer {
  /** Built-in HTML template theme identifiers. */
  public static final Set<String> VALID_TEMPLATES = Set.of("classic", "modern", "compact");

  private final String templateName;
  private final String templateContent;

  /** Loads and validates HTML template {@code templateName}. */
  public HtmlRenderer(String templateName) {
    if (templateName == null || templateName.isBlank()) {
      throw new ResumeException("Template name cannot be blank");
    }
    String clean = templateName.trim().toLowerCase(Locale.ROOT);
    if (!VALID_TEMPLATES.contains(clean)) {
      throw new ResumeException(
          "Unknown HTML template '" + templateName + "' (expected classic, modern, or compact)");
    }
    this.templateName = clean;
    this.templateContent = loadResourceTemplate("/templates/" + clean + ".html");
  }

  /** Returns the selected template identifier. */
  public String templateName() {
    return templateName;
  }

  @Override
  public String render(ResumeProfile profile) {
    Map<String, Object> ctx = ResumeContext.build(profile);
    return TemplateEngine.render(templateContent, ctx, true);
  }

  private static String loadResourceTemplate(String path) {
    try (InputStream in = HtmlRenderer.class.getResourceAsStream(path)) {
      if (in == null) {
        throw new ResumeException("Missing bundled template resource: " + path);
      }
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    } catch (IOException ex) {
      throw new ResumeException("Failed reading template resource: " + path, ex);
    }
  }
}
