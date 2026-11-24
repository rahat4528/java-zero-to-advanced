package dev.javaprojects.library;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** CSV persistence repository for {@link Member} records. */
public final class MemberRepository {
  private static final String HEADER = "id,name";
  private final Path path;

  /** Creates a member repository backed by {@code path}. */
  public MemberRepository(Path path) {
    this.path = Objects.requireNonNull(path, "path must not be null");
  }

  /** Loads all persisted members, returning an empty list if missing. */
  public List<Member> loadAll() throws IOException {
    if (!Files.exists(path)) {
      return List.of();
    }
    List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
    List<Member> result = new ArrayList<>();
    for (int i = 0; i < lines.size(); i++) {
      String line = lines.get(i).trim();
      if (line.isEmpty() || (i == 0 && line.equalsIgnoreCase(HEADER))) {
        continue;
      }
      List<String> fields = CsvLineCodec.decodeRow(line);
      if (fields.size() != 2) {
        throw new LibraryException("Corrupt member CSV line " + (i + 1));
      }
      result.add(new Member(Long.parseLong(fields.get(0)), fields.get(1)));
    }
    return List.copyOf(result);
  }

  /** Saves all members to disk in UTF-8 CSV format. */
  public void saveAll(List<Member> members) throws IOException {
    Objects.requireNonNull(members, "members must not be null");
    Path parent = path.toAbsolutePath().getParent();
    if (parent != null) {
      Files.createDirectories(parent);
    }
    List<String> lines = new ArrayList<>(members.size() + 1);
    lines.add(HEADER);
    for (Member member : members) {
      lines.add(CsvLineCodec.encodeRow(List.of(Long.toString(member.id()), member.name())));
    }
    Files.write(path, lines, StandardCharsets.UTF_8);
  }
}
