# Contributing Guide

Thank you for contributing to **60 Java Projects — Zero to Advanced**! Please adhere to these project integrity rules before submitting changes.

---

## 1. Hard Architectural Rules

1. **Java Only**: All production and test source code must be written in Java 21 (`maven.compiler.release=21`). Build definitions use `pom.xml`, and model/data downloaders use small `scripts/fetch_*.sh` / `.ps1` scripts.
2. **Complete Independence**: Never introduce a parent POM, shared core library, or cross-project reference. Small utilities should remain self-contained per project.
3. **No Secrets or Large Binaries**: Never commit API keys, tokens, real credentials, `target/` output, compiled `.jar` files, trained models, datasets, or native libraries.
4. **Fictional Data Only**: Sample CSVs, databases, resumes, banking ledgers, and crime records must remain strictly fictional.
5. **Zero Warnings & Passing Tests**: Every change must compile cleanly with `-Xlint:all` (`-Werror`), pass `./mvnw -B -ntp clean verify` and `-Pquality`, and report any unverified hardware/external behavior honestly.

---

## 2. Canonical Project Layout

```text
Project-Name/
├── src/
│   ├── main/java/dev/javaprojects/<slug>/
│   ├── main/resources/
│   ├── test/java/dev/javaprojects/<slug>/
│   └── test/resources/
├── config/checkstyle.xml
├── docs/                  (ARCHITECTURE.md required for 03-Advanced)
├── scripts/               (only when external models/data are downloaded)
├── .mvn/wrapper/
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .env.example           (when secrets or env config are supported)
├── .gitignore
└── README.md
```

---

## 3. Verification Checklist

Before finalizing work on a project:
1. Run `./mvnw -B -ntp clean verify` and `./mvnw -B -ntp clean verify -Pquality`.
2. Execute the packaged JAR (`java -jar target/<artifact>.jar`) and capture real output for the project's `README.md`.
3. Confirm all 12 required README sections are accurate and up to date.
4. Update [PROGRESS.md](../PROGRESS.md) with exact test counts, build status, and unverified items.
