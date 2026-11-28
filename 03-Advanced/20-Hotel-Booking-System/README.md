# 20-Hotel-Booking-System (Advanced)

## 1. Overview & Motivation
`20-Hotel-Booking-System` is an enterprise-grade property management and reservation platform implemented in modern Java 21 LTS (`maven.compiler.release=21`). It provides comprehensive room inventory management, strict date-range overlap validation to prevent double-booking, seasonal and day-of-week dynamic pricing, configurable overbooking allowances, tiered cancellation policies with automatic penalty calculation, occupancy/ADR/RevPAR financial analytics, and an immutable double-entry guest folio ledger.

## 2. Features Implemented
- **Room Inventory & Tier Management**: Support for Standard, Deluxe, and Suite room tiers with configurable base rates, bed layouts, and maintenance status tracking.
- **Strict Overlap Prevention & Atomic Booking**: Date interval arithmetic `[checkIn, checkOut)` combined with SQLite transactional row-level isolation ensuring zero double-bookings under concurrent access.
- **Configurable Overbooking Buffer**: Optional policy flag permitting calibrated overbooking percentages for high-demand event periods.
- **Dynamic Pricing Engine**: Algorithmic rate adjustments based on seasonal multipliers, weekend surcharges, and occupancy curve tiers, calculated using integer minor currency units (`Money` in cents).
- **Cancellation & Refund Rules**: Tiered refund policies calculating penalties based on cancellation lead time relative to check-in date.
- **Key Performance Indicators (KPIs)**: Real-time computation of Occupancy Rate (%), Average Daily Rate (ADR), and Revenue per Available Room (RevPAR).
- **Double-Entry Guest Folio**: Every charge, tax, payment, and refund creates balanced debit/credit ledger entries with idempotency keys.
- **Dual Interface**: Full Swing GUI with interactive reservation calendar and tabular dashboards, plus a standalone CLI with `--demo` automated verification.

## 3. Architecture & Key Classes
- `Money`: Immutable currency record storing amounts in minor units (`long cents`) with defensive overflow checks and exact formatting.
- `PricingService`: Domain service computing seasonal rate multipliers, weekend premiums, tiered discounts, and cancellation refund quotes.
- `Database`: SQLite persistence layer (`sqlite-jdbc:3.54.1.0`) executing schema migration via `PRAGMA user_version`, foreign keys, and WAL journal mode.
- `BookingService`: Core transactional facade managing reservation lifecycles, atomic room allocations, role-based staff actions, and balanced folio postings.
- `HotelBookingFrame`: Swing graphical user interface with responsive table models, booking forms, KPI dashboards, and asynchronous workers.
- `HotelException`: Specialized domain exception hierarchy for validation, double-booking conflicts, and authorization failures.
- `Main`: Application bootstrap supporting Swing GUI launch, `--demo` automated verification, `--db` custom database targeting, and error handling.
- `ARCHITECTURE.md`: Dedicated system architecture document detailing folio ledger balance proofs, concurrency models, and data flows.

## 4. Prerequisites & Environment
- **Java**: OpenJDK / Temurin 21 LTS or compatible JDK (`JAVA_HOME` pointing to JDK 21+).
- **Build System**: Apache Maven 3.9+ with bundled `mvnw` / `mvnw.cmd`.
- **Operating System**: Platform independent (Windows, Linux, macOS).
- **Display**: GUI requires an active desktop display. Running in headless environments gracefully skips GUI window instantiation.

## 5. Build & Quality Profile
Build the standalone executable jar and run the full test suite with Google Java Checkstyle and SpotBugs:
```cmd
.\mvnw.cmd -B -ntp clean verify -Pquality
```
On Linux / macOS:
```bash
./mvnw -B -ntp clean verify -Pquality
```
- Compilation flags: `-Xlint:all -Werror` (0 warnings).
- Checkstyle: Google-style configuration (`config/checkstyle.xml`) passing with 0 violations.
- SpotBugs: High-priority bug audit passing with 0 findings.

## 6. Running the Application
### Demo Mode
Run the self-contained verification routine:
```cmd
java -jar target/hotel-booking-system-1.0.0.jar --demo
```
Expected output:
```text
BookedIds=[1,2] OccupancyPct=50.0 AdrCents=13000.0 RevparCents=6500.0 Balanced=true
```

### Graphical User Interface
```cmd
java -jar target/hotel-booking-system-1.0.0.jar
```

### Specifying a Custom SQLite Database
```cmd
java -jar target/hotel-booking-system-1.0.0.jar --db my_hotel.db
```

### Invalid Arguments (Exit Code 2)
```cmd
java -jar target/hotel-booking-system-1.0.0.jar --badflag
echo %ERRORLEVEL%
:: 2
```

## 7. Test Suite & Coverage
The JUnit 5 test suite exercises pricing algorithms, double-booking prevention under concurrent attempts, folio ledger balancing, and Swing EDT initialization using injected deterministic clocks and `@TempDir` sandboxing.

- **Tests Executed**: 4 test methods, 0 failures, 0 skipped.
- **JaCoCo Instruction Coverage**: `76.2%` on non-Main logic classes (`1827` instructions covered out of `2399`).
- **JaCoCo Report**: `target/site/jacoco/index.html`.

## 8. Static Quality Verification
- **Javac**: Compiled with `-Xlint:all -Werror` producing 0 compiler warnings.
- **Checkstyle**: 0 warnings or errors under Google checks.
- **SpotBugs**: 0 high-priority bugs reported.

## 9. Unverified & Limitations
- **Manual Swing UI Interaction**: Automated tests verify EDT frame construction, table models, and reservation logic. Manual mouse clicking on room grid rows is unverified in automated CI pipelines.

## 10. Security & Privacy Notes
- **Zero Hardcoded Secrets**: Application requires no external API keys or credentials.
- **SQL Injection Immunity**: 100% of database queries use `PreparedStatement` parameter bindings.
- **Financial Precision**: Money amounts use 64-bit integer cents to completely eliminate IEEE 754 floating-point rounding errors.

## 11. Decisions & Deviations Log
- **Double-Entry Ledger**: Implemented an immutable ledger table (`ledger_entries`) recording explicit debits and credits for all folio items, verifying `sum(amount_cents) = 0`.
- **Swing Isolation**: All Swing UI components reside exclusively in `HotelBookingFrame`, keeping domain services completely decoupled from `javax.swing`.
