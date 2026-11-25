package dev.javaprojects.emailvalidator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EmailValidatorTest {
  private record Case(String email, boolean expectedValid, ReasonCode expectedReason) {}

  @Test
  void evaluatesFortyPlusTableDrivenAddressesWithReasonCodes() {
    String label63 = "a".repeat(63);
    String label64 = "a".repeat(64);
    String local64 = "u".repeat(64);
    String local65 = "u".repeat(65);
    String domain254Overflow =
        "user@"
            + ("x".repeat(62) + ".")
            + ("y".repeat(62) + ".")
            + ("z".repeat(62) + ".")
            + ("w".repeat(62) + ".com");

    List<Case> cases =
        List.of(
            new Case("user@example.com", true, ReasonCode.VALID),
            new Case("first.last@example.co.uk", true, ReasonCode.VALID),
            new Case("user+tag@sub.domain.example.org", true, ReasonCode.VALID),
            new Case("a@b.io", true, ReasonCode.VALID),
            new Case("user_name%1@mail-host.dev", true, ReasonCode.VALID),
            new Case("user!alert@example.com", true, ReasonCode.VALID),
            new Case(local64 + "@example.com", true, ReasonCode.VALID),
            new Case("user@" + label63 + ".com", true, ReasonCode.VALID),
            new Case("123456@example.com", true, ReasonCode.VALID),
            new Case("a-b@c-d.museum", true, ReasonCode.VALID),
            new Case("x@a.b.c.d.example.net", true, ReasonCode.VALID),
            new Case("dev's@example.com", true, ReasonCode.VALID),
            new Case("", false, ReasonCode.EMPTY_INPUT),
            new Case("user name@example.com", false, ReasonCode.WHITESPACE_NOT_ALLOWED),
            new Case(" user@example.com", false, ReasonCode.WHITESPACE_NOT_ALLOWED),
            new Case("user@example.com ", false, ReasonCode.WHITESPACE_NOT_ALLOWED),
            new Case("user\t@example.com", false, ReasonCode.WHITESPACE_NOT_ALLOWED),
            new Case(domain254Overflow, false, ReasonCode.TOO_LONG_TOTAL),
            new Case("plainaddress", false, ReasonCode.MISSING_AT),
            new Case("a@b@example.com", false, ReasonCode.MULTIPLE_AT),
            new Case("@example.com", false, ReasonCode.EMPTY_LOCAL),
            new Case(local65 + "@example.com", false, ReasonCode.LOCAL_TOO_LONG),
            new Case("\"quoted\"@example.com", false, ReasonCode.UNSUPPORTED_QUOTED_LOCAL),
            new Case(".user@example.com", false, ReasonCode.LEADING_DOT_LOCAL),
            new Case("user.@example.com", false, ReasonCode.TRAILING_DOT_LOCAL),
            new Case("user..name@example.com", false, ReasonCode.CONSECUTIVE_DOTS_LOCAL),
            new Case("user(comment)@example.com", false, ReasonCode.INVALID_LOCAL_CHAR),
            new Case("user,name@example.com", false, ReasonCode.INVALID_LOCAL_CHAR),
            new Case("user@example.com!", false, ReasonCode.INVALID_DOMAIN_CHAR),
            new Case("user@", false, ReasonCode.EMPTY_DOMAIN),
            new Case("user@[192.168.1.1]", false, ReasonCode.UNSUPPORTED_IP_LITERAL),
            new Case("user@localhost", false, ReasonCode.MISSING_TLD),
            new Case("user@.example.com", false, ReasonCode.EMPTY_DOMAIN_LABEL),
            new Case("user@example.com.", false, ReasonCode.EMPTY_DOMAIN_LABEL),
            new Case("user@example..com", false, ReasonCode.EMPTY_DOMAIN_LABEL),
            new Case("user@" + label64 + ".com", false, ReasonCode.DOMAIN_LABEL_TOO_LONG),
            new Case("user@-example.com", false, ReasonCode.LEADING_HYPHEN_LABEL),
            new Case("user@example-.com", false, ReasonCode.TRAILING_HYPHEN_LABEL),
            new Case("user@example_host.com", false, ReasonCode.INVALID_DOMAIN_CHAR),
            new Case("user@example.c", false, ReasonCode.INVALID_TLD),
            new Case("user@example.123", false, ReasonCode.INVALID_TLD),
            new Case("user@example.c1", false, ReasonCode.INVALID_TLD));

    assertTrue(cases.size() >= 40);
    for (Case tc : cases) {
      ValidationResult res = EmailValidator.validateHandWritten(tc.email());
      assertEquals(tc.expectedValid(), res.valid(), "Validity mismatch for: " + tc.email());
      assertEquals(tc.expectedReason(), res.reasonCode(), "Reason mismatch for: " + tc.email());
    }
  }

  @Test
  void batchAuditComputesSummaryAndParserVsRegexDisagreements(@TempDir Path dir)
      throws IOException {
    Path file = dir.resolve("emails.txt");
    String content =
        "# Test batch\n"
            + "alex@example.com\n"
            + "a..b@example.com\n"
            + "user!tag@example.com\n"
            + "bad-email\n";
    Files.writeString(file, content, StandardCharsets.UTF_8);

    BatchEmailAuditor.AuditSummary summary = BatchEmailAuditor.auditFile(file);
    assertEquals(4, summary.total());
    assertEquals(2, summary.validCount());
    assertEquals(2, summary.invalidCount());
    // a..b@example.com (parser false, regex true) & user!tag@example.com (parser true, regex false)
    assertEquals(2, summary.diffCount());
  }
}
