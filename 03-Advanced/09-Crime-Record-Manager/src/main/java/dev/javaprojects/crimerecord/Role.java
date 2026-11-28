package dev.javaprojects.crimerecord;

/** Role-based access control levels enforced across service operations. */
public enum Role {
  ADMIN,
  OFFICER,
  VIEWER;

  /** True if this role may create/modify cases, persons, evidence, or notes. */
  public boolean canMutateRecords() {
    return this == ADMIN || this == OFFICER;
  }

  /** True if this role may view unmasked witness/person PII fields. */
  public boolean canViewSensitivePii() {
    return this == ADMIN || this == OFFICER;
  }

  /** True if this role may reopen a closed case or manage system accounts. */
  public boolean isAdmin() {
    return this == ADMIN;
  }
}
