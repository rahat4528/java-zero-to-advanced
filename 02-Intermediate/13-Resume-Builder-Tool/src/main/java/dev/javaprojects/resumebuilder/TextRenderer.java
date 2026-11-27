package dev.javaprojects.resumebuilder;

import java.util.Map;

/** Renders clean plain-text resumes for terminal display or ATS paste. */
public final class TextRenderer implements Renderer {
  private static final String TEMPLATE =
      "{{fullName}}\n"
          + "{{#if headline}}{{headline}}\n{{/if}}"
          + "{{#if contactLine}}{{contactLine}}\n{{/if}}\n"
          + "{{#if summary}}SUMMARY\n-------\n{{summary}}\n\n{{/if}}"
          + "{{#if experience}}EXPERIENCE\n----------\n"
          + "{{#each experience}}{{title}} | {{company}} ({{start}} - {{end}})\n"
          + "{{#each bullets}}  * {{.}}\n{{/each}}\n{{/each}}{{/if}}"
          + "{{#if education}}EDUCATION\n---------\n"
          + "{{#each education}}{{degree}}, {{institution}} ({{start}} - {{end}})\n"
          + "{{/each}}\n{{/if}}"
          + "{{#if skillsText}}SKILLS\n------\n{{skillsText}}\n\n{{/if}}"
          + "{{#if projects}}PROJECTS\n--------\n"
          + "{{#each projects}}- {{name}}{{#if url}} [{{url}}]{{/if}}"
          + "{{#if description}}: {{description}}{{/if}}\n{{/each}}\n{{/if}}"
          + "{{#if languages}}LANGUAGES\n---------\n{{languagesText}}\n{{/if}}";

  @Override
  public String render(ResumeProfile profile) {
    Map<String, Object> ctx = ResumeContext.build(profile);
    return TemplateEngine.render(TEMPLATE, ctx, false).trim() + "\n";
  }
}
