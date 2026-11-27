package dev.javaprojects.resumebuilder;

import java.util.Map;

/** Renders {@link ResumeProfile} cleanly as GitHub-flavored Markdown. */
public final class MarkdownRenderer implements Renderer {
  private static final String TEMPLATE =
      "# {{fullName}}\n"
          + "{{#if headline}}*{{headline}}*\n{{/if}}"
          + "{{#if contactLine}}{{contactLine}}\n{{/if}}\n"
          + "{{#if summary}}## Summary\n{{summary}}\n\n{{/if}}"
          + "{{#if experience}}## Experience\n"
          + "{{#each experience}}### {{title}} — {{company}} ({{start}} – {{end}})\n"
          + "{{#each bullets}}- {{.}}\n{{/each}}\n{{/each}}{{/if}}"
          + "{{#if education}}## Education\n"
          + "{{#each education}}- **{{degree}}**, {{institution}} ({{start}} – {{end}})\n"
          + "{{/each}}\n{{/if}}"
          + "{{#if skillsText}}## Skills\n{{skillsText}}\n\n{{/if}}"
          + "{{#if projects}}## Projects\n"
          + "{{#each projects}}- **{{name}}**{{#if url}} ({{url}}){{/if}}"
          + "{{#if description}}: {{description}}{{/if}}\n{{/each}}\n{{/if}}"
          + "{{#if languages}}## Languages\n{{languagesText}}\n{{/if}}";

  @Override
  public String render(ResumeProfile profile) {
    Map<String, Object> ctx = ResumeContext.build(profile);
    return TemplateEngine.render(TEMPLATE, ctx, false).trim() + "\n";
  }
}
