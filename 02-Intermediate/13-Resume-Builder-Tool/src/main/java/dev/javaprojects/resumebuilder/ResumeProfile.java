package dev.javaprojects.resumebuilder;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;
import java.util.Objects;

/**
 * Immutable resume domain model hierarchy persisted as JSON via Jackson and rendered to Markdown,
 * HTML, or plain text.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ResumeProfile(
    PersonalInfo personal,
    String summary,
    List<ExperienceItem> experience,
    List<EducationItem> education,
    List<String> skills,
    List<ProjectItem> projects,
    List<LanguageItem> languages) {

  /** Candidate header metadata. */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record PersonalInfo(
      String fullName,
      String headline,
      String email,
      String phone,
      String location,
      String website) {
    /** Normalizes null strings to empty values cleanly. */
    public PersonalInfo {
      fullName = safe(fullName);
      headline = safe(headline);
      email = safe(email);
      phone = safe(phone);
      location = safe(location);
      website = safe(website);
    }
  }

  /** Single work experience entry supporting {@code "Present"} as open end date. */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record ExperienceItem(
      String company, String title, String start, String end, List<String> bullets) {
    /** Copies bullet list defensively and normalizes null text fields. */
    public ExperienceItem {
      company = safe(company);
      title = safe(title);
      start = safe(start);
      end = safe(end);
      bullets = bullets == null ? List.of() : bullets.stream().map(ResumeProfile::safe).toList();
    }
  }

  /** Academic credential entry. */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record EducationItem(String institution, String degree, String start, String end) {
    /** Normalizes null text fields. */
    public EducationItem {
      institution = safe(institution);
      degree = safe(degree);
      start = safe(start);
      end = safe(end);
    }
  }

  /** Highlighted personal or open-source project entry. */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record ProjectItem(String name, String description, String url) {
    /** Normalizes null text fields. */
    public ProjectItem {
      name = safe(name);
      description = safe(description);
      url = safe(url);
    }
  }

  /** Spoken language and proficiency level entry. */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record LanguageItem(String language, String proficiency) {
    /** Normalizes null text fields. */
    public LanguageItem {
      language = safe(language);
      proficiency = safe(proficiency);
    }
  }

  /** Defensive-copies all collections and validates non-null personal block. */
  public ResumeProfile {
    Objects.requireNonNull(personal, "personal info must not be null");
    summary = safe(summary);
    experience = experience == null ? List.of() : List.copyOf(experience);
    education = education == null ? List.of() : List.copyOf(education);
    skills = skills == null ? List.of() : skills.stream().map(ResumeProfile::safe).toList();
    projects = projects == null ? List.of() : List.copyOf(projects);
    languages = languages == null ? List.of() : List.copyOf(languages);
  }

  private static String safe(String raw) {
    return raw == null ? "" : raw.trim();
  }
}
