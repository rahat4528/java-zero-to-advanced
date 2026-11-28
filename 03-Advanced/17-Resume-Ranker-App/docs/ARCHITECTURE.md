# Architecture — 17-Resume-Ranker-App

> [!IMPORTANT]
> **Fairness & Bias Disclaimer**: Automated keyword, bigram, and TF-IDF resume ranking is strictly a **human-assisted triage aid**, never an automated hiring or rejection decision maker. Automated scorers can still correlate unintentionally with phrasing style or proxy terms even with `--blind` PII stripping enabled. All shortlisted and non-shortlisted applicants require fair human review.

---

## 1. Overview & Goals
**17-Resume-Ranker-App** parses PDF (`org.apache.pdfbox:pdfbox`) and UTF-8 `.txt` resumes, optionally strips candidate PII (`--blind` masking names, emails, phones, URLs, and addresses prior to scoring), canonicalizes domain terms via configurable `skills.json` synonyms, extracts overlapping work-history date intervals anchored on an injected `Clock`, computes weighted TF-IDF cosine + skill-coverage + experience scores validated against `weights.json` (must sum to `1.0`), and exports transparent per-candidate match explanations.

---

## 2. Scoring & Pipeline
```text
Resume (.pdf / .txt)
  ├─▶ DocumentParser (PDFBox PDFTextStripper / UTF-8 read)
  ├─▶ Optional PiiRedactor (--blind strips contact/name lines BEFORE tokenization)
  ├─▶ ExperienceExtractor (parses "2020 - Present", merges intervals using Clock)
  ├─▶ TextAnalyzer (unigrams + bigrams + skills.json synonym canonicalization)
  └─▶ RankerService (validates weights.json sum == 1.0 -> cosine + coverage + exp)
```

---

## 3. Core Components

| Class | Responsibility |
| --- | --- |
| `RankerException` | Domain runtime exception covering invalid weights, unreadable PDFs, missing taxonomy/inputs, and CLI flags. |
| `ScoringWeights` | Jackson-loaded `weights.json` validating non-negative components summing to `1.0 ± 1e-6`. |
| `SkillTaxonomy` | Jackson-loaded `skills.json` mapping synonyms (`k8s -> kubernetes`, `js -> javascript`, etc.) across unigrams and bigrams. |
| `PiiRedactor` | Deterministic `--blind` redaction removing candidate headers, emails, phone numbers, URLs, and street suffixes before vectorization. |
| `ExperienceExtractor` | Parses employment date ranges (`MMM yyyy - Present`, `yyyy - yyyy`) and explicit years mentions, merging overlapping intervals safely via injected `Clock`. |
| `ResumeRanker` | Computes corpus IDF, TF-IDF cosine similarity, required/preferred skill coverage, normalized experience scores, and deterministic tie-broken rankings. |

---

## 4. Known Limitations
- Date-range parsing supports standard English month/year (`Jan 2021 - Present`), numeric `YYYY-YYYY`, and explicit `N+ years` phrases; multi-column graphical PDF layouts may interleave columns depending on PDFBox text extraction order.
- Included `samples/resumes/` (`12` fictional profiles) and `samples/jobs/` (`2` job descriptions) are 100% synthetic test fixtures.
