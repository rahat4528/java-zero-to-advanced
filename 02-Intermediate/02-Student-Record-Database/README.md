# 02-Student-Record-Database

A Java 21 SQLite CLI student record manager implementing normalized tables (`students`, `courses`, `enrollments`), cascading deletes, schema migrations (`PRAGMA user_version`), prepared-statement CRUD, credit-weighted transcripts, Top-N CGPA ranking, and RFC-4180 CSV import/export.

---

## 1. Overview
**02-Student-Record-Database** persists student records, courses, and semester enrollments inside SQLite via `org.xerial:sqlite-jdbc`. Domain repositories (`StudentRepository`, `CourseRepository`, `EnrollmentRepository`) execute parameterized `PreparedStatement` queries exclusively inside explicit transactions managed by `Database`, while `GradeService` computes per-semester GPA, CGPA, Top-N leaderboards, and batch CSV validation.

---

## 2. Problem Statement
Ad-hoc SQL scripts often construct queries via string concatenation (inviting SQL injection), forget SQLite's per-connection `PRAGMA foreign_keys = ON`, omit explicit transaction rollbacks on batch imports, or mix SQL and transcript calculation into console loops.

---

## 3. Objectives
- Maintain relational integrity (`UNIQUE(roll)`, `UNIQUE(code)`, `UNIQUE(student_id, course_id, semester)`, cascading delete on `students`, restrict delete on `courses`).
- Track schema upgrades cleanly through `PRAGMA user_version` (`v1 -> v2`).
- Compute per-semester credit-weighted GPA and cumulative CGPA rounded cleanly to 2 decimals (`HALF_UP`).
- Support literal storage of SQL-injection-shaped strings, keyword search, sorted listings, Top-N rankings, and error-reporting CSV import/export.

---

## 4. Features
- **Full CRUD & Cascading Delete**: Add, list, sort (`ROLL`, `NAME`, `DEPT`, `ENROLLED_YEAR`), search (LIKE-escaped), update, and cascade-delete students alongside courses and marks.
- **Per-Semester GPA & CGPA Transcripts**: Aligned console transcript displaying grades (`A+` through `F`), grade points (`4.00` scale), semester GPAs, and total CGPA.
- **Schema Migrator (`Database`)**: Enforces `PRAGMA foreign_keys = ON`, `PRAGMA busy_timeout = 5000`, `PRAGMA journal_mode = WAL` (file DBs), and incremental `v1 -> v2` indexing migrations.
- **CSV Import / Export (`CsvHelper`)**: Escapes commas/quotes per RFC-4180 and reports exact 1-based bad line numbers during import without crashing.

---

## 5. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — `Student`, `Course`, `Enrollment`, `Transcript`, `RankedStudent`, `CsvImportResult` records.
- **Database**: SQLite (`org.xerial:sqlite-jdbc:3.54.1.0`) behind `Database` + repository classes — required by the project specification for JDBC persistence, foreign-key constraints, and schema migrations.
- **Packaging**: `maven-shade-plugin` (`3.6.2`) builds the self-contained runnable JAR.
- **Testing & Quality**: JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google-style Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Internet / External Service Required**: No.

---

## 6. Folder Structure
```text
02-Student-Record-Database/
├── config/checkstyle.xml
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/java/dev/javaprojects/studentdb/
    │   ├── Course.java
    │   ├── CourseRepository.java
    │   ├── CsvHelper.java
    │   ├── Database.java
    │   ├── Enrollment.java
    │   ├── EnrollmentRepository.java
    │   ├── GradeService.java
    │   ├── Main.java
    │   ├── Menu.java
    │   ├── Student.java
    │   ├── StudentDbException.java
    │   ├── StudentRepository.java
    │   └── Transcript.java
    └── test/java/dev/javaprojects/studentdb/
        └── StudentDbTest.java
```

---

## 7. Prerequisites
- **JDK 21+** (`java` and `javac`)
- No external database server or internet access required (`sqlite-jdbc` embeds SQLite)

---

## 8. Build and Run

### Windows (PowerShell / CMD)
```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp clean verify -Pquality
java -jar target\student-record-database-1.0.0.jar
java -jar target\student-record-database-1.0.0.jar --db custom.db
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/student-record-database-1.0.0.jar
java -jar target/student-record-database-1.0.0.jar --db custom.db
```

---

## 9. Testing Instructions
```bash
./mvnw -B -ntp clean verify -Pquality
```
JaCoCo line coverage across domain/repository/service/DB classes (excluding CLI `Menu` and `Main`): `404/562` lines (`71.9%`); across all non-`Main` classes: `404/736` lines (`54.9%`). Tests run against shared-cache in-memory SQLite (`Database.openInMemory`) and `@TempDir`.

---

## 10. Demo Evidence
Captured from a scripted interactive run against `java -jar target\student-record-database-1.0.0.jar --db ...` creating two students, two courses, three enrollments, generating `CS-101` transcript, and printing Top-2 CGPA rankings:

```text
Transcript for Alex Mercer (CS-101, CSE)
SEMESTER     CODE       TITLE                      CREDITS MARKS   GRADE  POINTS
2026-Spring  CSE201     Algorithms                 3.0     86.00   A+     4.00
2026-Spring  MAT101     Linear Algebra             3.0     78.00   A      3.75
Semester 2026-Spring GPA: 3.88
Total Credits: 6.0 | CGPA: 3.88

1. Add Student           2. List Students (Sorted)   3. Edit/Delete Student
4. Search Students       5. Courses (Add / List)     6. Enroll & Record Marks
7. Student Transcript    8. Top-N by CGPA            9. CSV Import / Export
0. Exit
Choose option: How many top students (N): #1 | CS-101     | Alex Mercer            | Credits: 6.0 | CGPA: 3.88
#2 | CS-102     | Riya Sen               | Credits: 3.0 | CGPA: 3.50
```

---

## 11. Known Limitations
- On JDK 22+, `sqlite-jdbc` native library loading prints a JVM restricted-method warning unless `--enable-native-access=ALL-UNNAMED` is passed to `java`.
- Grade brackets follow a built-in 10-tier `4.00` university scale in `GradeService`.

---

## 12. Testing Status
- **Built**: Yes (`maven.compiler.release=21` compiled with `JBR-25.0.2`, `-Xlint:all -Werror`, zero warnings; Checkstyle + SpotBugs `-Pquality` passed with 0 findings).
- **Run**: Yes (end-to-end interactive CLI session adding students/courses/enrollments, generating transcripts, and querying Top-N CGPA against SQLite).
- **Tested**: 3 / 3 JUnit 5 tests passed (0 failed, 0 skipped).
- **Unverified**: None.
