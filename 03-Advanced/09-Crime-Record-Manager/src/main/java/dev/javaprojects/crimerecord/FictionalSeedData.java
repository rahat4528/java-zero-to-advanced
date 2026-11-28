package dev.javaprojects.crimerecord;

/** Seeds 100% fictional training records for educational verification and UI demos. */
public final class FictionalSeedData {
  private FictionalSeedData() {}

  /** Populates fictional users, warehouse/training cases, persons, evidence custody, and notes. */
  public static long seed(
      AuthService auth,
      CrimeRecordService records,
      char[] adminPass,
      char[] officerPass,
      char[] viewerPass) {
    auth.createUser(null, "fictional_admin", adminPass.clone(), Role.ADMIN, "Supervisor A. Mercer");
    auth.createUser(
        null, "fictional_officer", officerPass.clone(), Role.OFFICER, "Inspector K. Vance");
    auth.createUser(null, "fictional_viewer", viewerPass.clone(), Role.VIEWER, "Analyst R. Lin");

    AuthService.Session admin = auth.login("fictional_admin", adminPass.clone());
    try {
      long c1 =
          records.createCase(
              admin,
              "CR-FICT-001",
              "Warehouse Prototype Telemetry Simulation",
              "Asset Simulation",
              CrimeRecordService.Severity.HIGH,
              "Fictional drill tracking access-badge log discrepancies at Sector 4.",
              "Inspector K. Vance");
      records.addPerson(
          admin,
          c1,
          "Jordon Hollis (Fictional)",
          "Witness",
          "1991-04-12",
          "555-0199",
          "404 Simulation Plaza, Fictional City");
      long ev1 =
          records.addEvidence(
              admin,
              c1,
              "EV-FICT-101",
              "Simulated Keycard Telemetry Drive #9",
              "Inspector K. Vance");
      records.transferCustody(admin, ev1, "Digital Lab Vault", "SHA-256 verification imaging");
      records.addNote(
          admin, c1, "Fictional drill audit note: cross-checked entry gate timestamps.");

      long c2 =
          records.createCase(
              admin,
              "CR-FICT-002",
              "Archived Server Rack Inventory Drill",
              "Audit Exercise",
              CrimeRecordService.Severity.LOW,
              "Closed fictional inventory reconciliation training scenario.",
              "Inspector K. Vance");
      records.updateCaseStatus(
          admin, c2, CrimeRecordService.CaseStatus.CLOSED, "Drill completed");
      return c1;
    } finally {
      auth.logout(admin);
    }
  }
}
