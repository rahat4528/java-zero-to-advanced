package dev.javaprojects.resumebuilder;

/** Contract implemented by output format renderers (Markdown, HTML templates, plain text). */
@FunctionalInterface
public interface Renderer {
  /** Renders {@code profile} into its target textual representation. */
  String render(ResumeProfile profile);
}
