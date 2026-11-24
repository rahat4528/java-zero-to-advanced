package dev.javaprojects.library;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** CSV persistence repository for {@link Loan} records. */
public final class LoanRepository {
  private static final String HEADER = "id,bookId,memberId,issueDate,dueDate,returnDate,fineUnits";
  private final Path path;

  /** Creates a loan repository backed by {@code path}. */
  public LoanRepository(Path path) {
    this.path = Objects.requireNonNull(path, "path must not be null");
  }

  /** Loads all persisted loans, returning an empty list if missing. */
  public List<Loan> loadAll() throws IOException {
    if (!Files.exists(path)) {
      return List.of();
    }
    List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
    List<Loan> result = new ArrayList<>();
    for (int i = 0; i < lines.size(); i++) {
      String line = lines.get(i).trim();
      if (line.isEmpty() || (i == 0 && line.equalsIgnoreCase(HEADER))) {
        continue;
      }
      List<String> fields = CsvLineCodec.decodeRow(line);
      if (fields.size() != 7) {
        throw new LibraryException("Corrupt loan CSV line " + (i + 1));
      }
      LocalDate returnDate = fields.get(5).isEmpty() ? null : LocalDate.parse(fields.get(5));
      result.add(
          new Loan(
              Long.parseLong(fields.get(0)),
              Long.parseLong(fields.get(1)),
              Long.parseLong(fields.get(2)),
              LocalDate.parse(fields.get(3)),
              LocalDate.parse(fields.get(4)),
              returnDate,
              Long.parseLong(fields.get(6))));
    }
    return List.copyOf(result);
  }

  /** Saves all loans to disk in UTF-8 CSV format. */
  public void saveAll(List<Loan> loans) throws IOException {
    Objects.requireNonNull(loans, "loans must not be null");
    Path parent = path.toAbsolutePath().getParent();
    if (parent != null) {
      Files.createDirectories(parent);
    }
    List<String> lines = new ArrayList<>(loans.size() + 1);
    lines.add(HEADER);
    for (Loan loan : loans) {
      lines.add(
          CsvLineCodec.encodeRow(
              List.of(
                  Long.toString(loan.id()),
                  Long.toString(loan.bookId()),
                  Long.toString(loan.memberId()),
                  loan.issueDate().toString(),
                  loan.dueDate().toString(),
                  loan.returnDate() == null ? "" : loan.returnDate().toString(),
                  Long.toString(loan.fineUnits()))));
    }
    Files.write(path, lines, StandardCharsets.UTF_8);
  }
}
