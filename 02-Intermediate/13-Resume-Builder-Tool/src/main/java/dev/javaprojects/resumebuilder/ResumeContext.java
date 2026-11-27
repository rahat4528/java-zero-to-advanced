package dev.javaprojects.resumebuilder;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Converts {@link ResumeProfile} records into structured maps consumed by {@link TemplateEngine}.
 */
public final class ResumeContext {
  private ResumeContext() {}

  /** Builds root key-value/list context omitting optional empty sections cleanly. */
  public static Map<String, Object> build(ResumeProfile profile) {
    Objects.requireNonNull(profile, "profile must not be null");
    Map<String, Object> ctx = new LinkedHashMap<>();
    ResumeProfile.PersonalInfo p = profile.personal();
    ctx.put("fullName", p.fullName());
    ctx.put("headline", p.headline());
    ctx.put("email", p.email());
    ctx.put("phone", p.phone());
    ctx.put("location", p.location());
    ctx.put("website", p.website());
    ctx.put("contactLine", joinNonBlank(" | ", p.email(), p.phone(), p.location(), p.website()));
    ctx.put("summary", profile.summary());

    List<Map<String, Object>> expList = new ArrayList<>();
    for (ResumeProfile.ExperienceItem item : profile.experience()) {
      Map<String, Object> row = new LinkedHashMap<>();
      row.put("company", item.company());
      row.put("title", item.title());
      row.put("start", item.start());
      row.put("end", item.end().isBlank() ? "Present" : item.end());
      row.put("bullets", item.bullets());
      expList.add(row);
    }
    ctx.put("experience", expList);

    List<Map<String, Object>> eduList = new ArrayList<>();
    for (ResumeProfile.EducationItem item : profile.education()) {
      Map<String, Object> row = new LinkedHashMap<>();
      row.put("institution", item.institution());
      row.put("degree", item.degree());
      row.put("start", item.start());
      row.put("end", item.end());
      eduList.add(row);
    }
    ctx.put("education", eduList);

    ctx.put("skills", profile.skills());
    ctx.put("skillsText", String.join(", ", profile.skills()));

    List<Map<String, Object>> projList = new ArrayList<>();
    for (ResumeProfile.ProjectItem item : profile.projects()) {
      Map<String, Object> row = new LinkedHashMap<>();
      row.put("name", item.name());
      row.put("description", item.description());
      row.put("url", item.url());
      projList.add(row);
    }
    ctx.put("projects", projList);

    List<Map<String, Object>> langList = new ArrayList<>();
    List<String> langDisplay = new ArrayList<>();
    for (ResumeProfile.LanguageItem item : profile.languages()) {
      Map<String, Object> row = new LinkedHashMap<>();
      row.put("language", item.language());
      row.put("proficiency", item.proficiency());
      langList.add(row);
      langDisplay.add(
          item.proficiency().isBlank()
              ? item.language()
              : (item.language() + " (" + item.proficiency() + ")"));
    }
    ctx.put("languages", langList);
    ctx.put("languagesText", String.join(", ", langDisplay));
    return ctx;
  }

  private static String joinNonBlank(String sep, String... items) {
    List<String> nonEmpty = new ArrayList<>();
    for (String s : items) {
      if (s != null && !s.isBlank()) {
        nonEmpty.add(s);
      }
    }
    return String.join(sep, nonEmpty);
  }
}
