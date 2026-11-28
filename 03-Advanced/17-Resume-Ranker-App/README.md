# 17-Resume-Ranker-App

> [!IMPORTANT]
> **Fairness & Bias Disclaimer**: Automated TF-IDF cosine, bigram, and skill-taxonomy scoring is strictly a **human triage aid**, not an automated hiring/rejection engine. Even with `--blind` PII redaction active, phrasing patterns can correlate indirectly with protected attributes. Every candidate requires equitable human review.

A Java 21 resume parsing and ranking engine supporting PDF (`org.apache.pdfbox:pdfbox`) and UTF-8 `.txt`/`.md` resumes, unigram + bigram tokenization, configurable `skills.json` synonym expansion, injected-`Clock` interval merging experience extraction, validated `weights.json` (`sum == 1.0`), weighted TF-IDF cosine + skill coverage scoring, `--blind` PII stripping, and `12` bundled fictional sample resumes paired with `2` sample job descriptions.

---

## 1. Overview & Architecture
**17-Resume-Ranker-App** separates PDF/text parsing (`ResumeParser`), blind PII redaction (`PiiRedactor`), overlapping date-interval experience extraction (`ExperienceExtractor`), synonym canonicalization (`SkillTaxonomy`), validated weight math (`ScoringWeights`), and ranking (`ResumeRanker`). See [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) for component layout and scoring caveats.

---

## 2. Problem Statement
Manual resume screening struggles to compare PDF and text resumes consistently, fails to recognize equivalent technical terms (`k8s` vs `kubernetes`, `postgres` vs `postgresql`), double-counts overlapping jobs when summing work experience, silently breaks if configuration weights fail to sum to `1.0`, or leaks names/emails/phones during unbiased review.

---

## 3. Objectives
- Extract PDF text reliably via Apache PDFBox 3.0.8 alongside UTF-8 plain text.
- Tokenize unigrams and bigrams and map domain aliases via `skills.json`.
- Extract and merge overlapping employment intervals cleanly (`Jan 2020 - Dec 2022` + `Jan 2021 - Dec 2023 -> 4.0 years`) anchored to an injected `Clock`.
- Enforce non-negative `weights.json` coefficients summing strictly to `1.0 ± 1e-6`.
- Provide `--blind` redaction removing candidate header lines, emails, phones, and URLs before scoring so PII never shifts rankings.

---

## 4. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — records, `YearMonth`, regex interval merging, injected `Clock`.
- **PDF & JSON Libraries**: `org.apache.pdfbox:pdfbox:3.0.8` + `com.fasterxml.jackson.core:jackson-databind:2.23.0`.
- **Packaging & Quality**: `maven-shade-plugin` (`3.6.2`), JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Internet / External Service Required**: No.

---

## 5. Folder Structure
```text
17-Resume-Ranker-App/
├── config/checkstyle.xml
├── docs/ARCHITECTURE.md
├── samples/
│   ├── jobs/          (2 fictional job descriptions)
│   └── resumes/       (12 fictional candidate resumes)
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/resources/
    │   ├── skills.json
    │   └── weights.json
    ├── main/java/dev/javaprojects/resumeranker/
    │   ├── ExperienceExtractor.java
    │   ├── Main.java
    │   ├── PiiRedactor.java
    │   ├── RankerException.java
    │   ├── ResumeParser.java
    │   ├── ResumeRanker.java
    │   ├── ScoringWeights.java
    │   └── SkillTaxonomy.java
    └── test/java/dev/javaprojects/resumeranker/
        └── ResumeRankerTest.java
```

---

## 6. Prerequisites
- **JDK 21+** (`java` and `javac`)

---

## 7. Build and Run

### Windows (PowerShell / CMD)
```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp clean verify -Pquality
java -jar target\resume-ranker-app-1.0.0.jar --demo
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/resume-ranker-app-1.0.0.jar --demo
```

---

## 8. How to Use
- Rank a folder of `.pdf`/`.txt` resumes against a job description with `--blind` PII removal:
  - `java -jar target/resume-ranker-app-1.0.0.jar rank --job samples/jobs/senior-java-backend.txt --resumes samples/resumes --min-years 4 --blind`
- Override bundled taxonomy/weights cleanly:
  - `--skills path/to/skills.json --weights path/to/weights.json`
- Run the bundled 12-resume `--blind` demo:
  - `java -jar target/resume-ranker-app-1.0.0.jar --demo`

---

## 9. Sample Output (`--demo`)
```text
NOTE: Automated score is a triage aid only — final decisions require human review.
#1 01_alex_rivera_fict.txt  Score=0.791 Exp=7.9y Matched=[java, postgresql, kubernetes, docker, cicd, junit, rest api, java spring, spring boot, boot postgresql, postgresql kubernetes, kubernetes docker, distributed systems, ci/cd junit] ...
#2 02_priya_nair_fict.txt   Score=0.563 Exp=6.9y Matched=[java, postgresql, kubernetes, docker, cicd, junit, backend engineer, spring boot] ...
...
#12 11_tarik_mensah_fict.txt Score=0.150 Exp=5.0y Matched=[] ...
```

---

## 10. Testing Instructions
```bash
./mvnw.cmd -B -ntp clean verify -Pquality
```
`ResumeRankerTest` passes `3/3` tests (`0` failures, `0` skipped), Checkstyle passes with `0` violations, and SpotBugs reports `0` bugs. JaCoCo line coverage across all non-`Main` classes (`ResumeRanker`, `ExperienceExtractor`, `PiiRedactor`, `SkillTaxonomy`, `ScoringWeights`, `ResumeParser`, `RankerException`) is `261/304` (`85.9%`). Verified cases cover invalid `weights.json` rejection, overlapping work-history interval merging + injected `Clock` time travel, PDFBox PDF resume creation & extraction, `--blind` PII parity across differing candidate names/emails, `k8s`/`postgres` synonym canonicalization, and accurate ranking across all 12 fictional resumes and 2 job specs.

---

## 11. Known Limitations & Engineering Decisions
- Multi-column graphic PDFs rely on PDFBox linear stream extraction order.
- Automated ranking never serves as a sole hiring filter.
