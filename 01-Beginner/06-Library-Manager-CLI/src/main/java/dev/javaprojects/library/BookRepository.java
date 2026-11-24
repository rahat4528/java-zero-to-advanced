package dev.javaprojects.library;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** CSV persistence repository for {@link Book} records. */
public final class BookRepository {
  private static final String HEADER = "id,title,author,isbn,totalCopies,availableCopies";
  private final Path path;

  /** Creates a book repository backed by {@code path}. */
  public BookRepository(Path path) {
    this.path = Objects.requireNonNull(path, "path must not be null");
  }

  /** Loads all persisted books, returning an empty list when the file does not exist. */
  public List<Book> loadAll() throws IOException {
    if (!Files.exists(path)) {
      return List.of();
    }
    List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
    List<Book> result = new ArrayList<>();
    for (int i = 0; i < lines.size(); i++) {
      String line = lines.get(i).trim();
      if (line.isEmpty() || (i == 0 && line.equalsIgnoreCase(HEADER))) {
        continue;
      }
      List<String> fields = CsvLineCodec.decodeRow(line);
      if (fields.size() != 6) {
        throw new LibraryException("Corrupt book CSV line " + (i + 1));
      }
      result.add(
          new Book(
              Long.parseLong(fields.get(0)),
              fields.get(1),
              fields.get(2),
              fields.get(3),
              Integer.parseInt(fields.get(4)),
              Integer.parseInt(fields.get(5))));
    }
    return List.copyOf(result);
  }

  /** Saves all books to disk in UTF-8 CSV format. */
  public void saveAll(List<Book> books) throws IOException {
    Objects.requireNonNull(books, "books must not be null");
    Path parent = path.toAbsolutePath().getParent();
    if (parent != null) {
      Files.createDirectories(parent);
    }
    List<String> lines = new ArrayList<>(books.size() + 1);
    lines.add(HEADER);
    for (Book book : books) {
      lines.add(
          CsvLineCodec.encodeRow(
              List.of(
                  Long.toString(book.id()),
                  book.title(),
                  book.author(),
                  book.isbn(),
                  Integer.toString(book.totalCopies()),
                  Integer.toString(book.availableCopies()))));
    }
    Files.write(path, lines, StandardCharsets.UTF_8);
  }
}
