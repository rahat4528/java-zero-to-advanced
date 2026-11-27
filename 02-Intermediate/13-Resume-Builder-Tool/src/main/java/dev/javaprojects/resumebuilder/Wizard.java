package dev.javaprojects.resumebuilder;

import java.io.PrintStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Scanner;

/** Interactive console wizard collecting all resume profile sections step by step. */
public final class Wizard {
  private final Scanner in;
  private final PrintStream out;

  /** Constructs a CLI wizard bound to {@code in} and {@code out}. */
  public Wizard(Scanner in, PrintStream out) {
    this.in = Objects.requireNonNull(in, "in must not be null");
    this.out = Objects.requireNonNull(out, "out must not be null");
  }

  /** Prompts interactively through personal info, summary, experience, education, and skills. */
  public ResumeProfile collectProfile() {
    out.println("=== Resume Builder Wizard ===");
    String fullName = ask("Full name: ");
    String headline = ask("Headline (optional): ");
    String email = ask("Email: ");
    String phone = ask("Phone (optional): ");
    String location = ask("Location (optional): ");
    String website = ask("Website / portfolio URL (optional): ");
    final ResumeProfile.PersonalInfo personal =
        new ResumeProfile.PersonalInfo(fullName, headline, email, phone, location, website);

    final String summary = ask("Professional summary (single paragraph, Enter to skip): ");

    List<ResumeProfile.ExperienceItem> experience = new ArrayList<>();
    while (askYesNo("Add an experience entry?")) {
      String company = ask("  Company: ");
      String title = ask("  Job title: ");
      String start = ask("  Start (YYYY-MM): ");
      String end = ask("  End (YYYY-MM or Present): ");
      List<String> bullets = new ArrayList<>();
      while (true) {
        String bullet = ask("  Achievement bullet (empty Enter to finish): ");
        if (bullet.isBlank()) {
          break;
        }
        bullets.add(bullet);
      }
      experience.add(new ResumeProfile.ExperienceItem(company, title, start, end, bullets));
    }

    List<ResumeProfile.EducationItem> education = new ArrayList<>();
    while (askYesNo("Add an education entry?")) {
      String inst = ask("  Institution: ");
      String degree = ask("  Degree / program: ");
      String start = ask("  Start (YYYY or YYYY-MM): ");
      String end = ask("  End (YYYY or YYYY-MM): ");
      education.add(new ResumeProfile.EducationItem(inst, degree, start, end));
    }

    String rawSkills = ask("Skills (comma-separated, Enter to skip): ");
    List<String> skills =
        rawSkills.isBlank()
            ? List.of()
            : Arrays.stream(rawSkills.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();

    List<ResumeProfile.ProjectItem> projects = new ArrayList<>();
    while (askYesNo("Add a project entry?")) {
      String projectName = ask("  Project name: ");
      String desc = ask("  Description: ");
      String url = ask("  URL (optional): ");
      projects.add(new ResumeProfile.ProjectItem(projectName, desc, url));
    }

    List<ResumeProfile.LanguageItem> languages = new ArrayList<>();
    while (askYesNo("Add a spoken language?")) {
      String lang = ask("  Language: ");
      String prof = ask("  Proficiency (e.g. Native, C1): ");
      languages.add(new ResumeProfile.LanguageItem(lang, prof));
    }

    return new ResumeProfile(
        personal, summary, experience, education, skills, projects, languages);
  }

  private String ask(String prompt) {
    out.print(prompt);
    return in.hasNextLine() ? in.nextLine().trim() : "";
  }

  private boolean askYesNo(String prompt) {
    out.print(prompt + " [y/N]: ");
    if (!in.hasNextLine()) {
      return false;
    }
    String ans = in.nextLine().trim().toLowerCase(Locale.ROOT);
    return "y".equals(ans) || "yes".equals(ans);
  }
}
