# 06-Car-Rental-System

A Java 21 SQLite CLI vehicle rental management system featuring a sealed polymorphic `Vehicle` hierarchy (`Car`, `Bike`, `Van`), half-open `[start, end)` booking interval collision detection, weekend/multi-day/late-return pricing, 48-hour cancellation tiers, odometer & damage return settlement, and itemized text invoices.

---

## 1. Overview
**06-Car-Rental-System** separates fleet pricing (`PricingEngine`), half-open interval checks (`AvailabilityService`), SQLite repositories (`Database`, `VehicleRepository`, `CustomerRepository`, `BookingRepository`), orchestration (`BookingService`), and CLI menu I/O (`Menu`, `Main`).

---

## 2. Problem Statement
Rental trackers that rely on inclusive end dates often block same-day vehicle turnovers, apply floating-point math to tiered discounts and late penalties, or fail to prevent double-bookings across concurrent transactions.

---

## 3. Objectives
- Model fleet tiers (`Car`, `Bike`, `Van`) via an abstract sealed `Vehicle` hierarchy overriding `dailyRateCents()` and `depositCents()`.
- Enforce half-open reservation windows `[start, end)` inside atomic SQLite transactions so touching turnarounds succeed while overlapping ranges fail cleanly.
- Compute weekend surcharges (`+10%` on Sat/Sun), multi-day discounts (`-10%` for `>= 7` days), late return fees (`150%` of base daily rate per late day), and `>= 48h` vs `< 48h` cancellation fees using an injected UTC `Clock`.
- Update vehicle odometer mileage on return and generate itemized text invoices.

---

## 4. Features
- **Polymorphic Fleet Hierarchy**: `Car` (`$60.00/day`, `$200.00` deposit), `Bike` (`$25.00/day`, `$75.00` deposit), and `Van` (`$95.00/day`, `$350.00` deposit).
- **Half-Open Availability Engine (`[start, end)`)**: Allows back-to-back bookings (`[Jun 5, Jun 10)` and `[Jun 10, Jun 15)`) while blocking overlapping ranges inside DB transactions.
- **Pricing & Settlement (`PricingEngine`)**: Itemized weekend surcharges, 7-day discount threshold, 150%/day late penalties, mileage & damage capture, and 48h cancellation cutoff checks.
- **Interactive CLI & `--demo`**: Full text menu with input validation plus non-interactive demo showcase.

---

## 5. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — `sealed abstract class Vehicle`, records (`Money`, `Customer`, `Booking`, `PriceBreakdown`), pattern-matching `switch` expressions.
- **Database**: SQLite (`org.xerial:sqlite-jdbc:3.54.1.0`) with `PRAGMA foreign_keys = ON`, `PRAGMA busy_timeout = 5000`, `PRAGMA journal_mode = WAL` (file DBs), and `PRAGMA user_version` migrations.
- **Packaging & Quality**: `maven-shade-plugin` (`3.6.2`), JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Internet / External Service Required**: No.

---

## 6. Folder Structure
```text
06-Car-Rental-System/
├── config/checkstyle.xml
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/java/dev/javaprojects/carrental/
    │   ├── AvailabilityService.java
    │   ├── Bike.java
    │   ├── Booking.java
    │   ├── BookingRepository.java
    │   ├── BookingService.java
    │   ├── BookingStatus.java
    │   ├── Car.java
    │   ├── Customer.java
    │   ├── CustomerRepository.java
    │   ├── Database.java
    │   ├── Main.java
    │   ├── Menu.java
    │   ├── Money.java
    │   ├── PricingEngine.java
    │   ├── RentalException.java
    │   ├── Van.java
    │   ├── Vehicle.java
    │   ├── VehicleRepository.java
    │   └── VehicleType.java
    └── test/java/dev/javaprojects/carrental/
        └── CarRentalTest.java
```

---

## 7. Prerequisites
- **JDK 21+** (`java` and `javac`)
- No external database server or internet connection needed

---

## 8. Build and Run

### Windows (PowerShell / CMD)
```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp clean verify -Pquality
java -jar target\car-rental-system-1.0.0.jar
java -jar target\car-rental-system-1.0.0.jar --demo
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/car-rental-system-1.0.0.jar
java -jar target/car-rental-system-1.0.0.jar --demo
```

---

## 9. Testing Instructions
```bash
./mvnw -B -ntp clean verify -Pquality
```
JaCoCo line coverage across core domain, pricing, availability, repository, and service classes (`Main` and `Menu` excluded) is `436/546` lines (`79.9%`; `436/674`, `64.7%` across all non-`Main` classes). Tests verify overlap combinations, weekend surcharge math, the 6-vs-7-day discount boundary, late fees, 48h cancellation cutoff via fake `Clock`, polymorphic rates, and return/invoice totals.

---

## 10. Demo Evidence
Captured from real invocations of `target\car-rental-system-1.0.0.jar`:

```text
> java -jar target\car-rental-system-1.0.0.jar --demo
========================================
INVOICE #1       Status: RETURNED
========================================
Customer : Alice Rivera (License: DL-9001 | Tel: +1-555-0102)
Vehicle  : [CAR] Toyota Camry (ABC-101)
Period   : [2026-07-10, 2026-07-13) (3 day(s))
Odometer : 18400 km -> 18820 km
----------------------------------------
Base Quote       :    $192.00
Security Deposit :    $200.00
Late Fee         :     $90.00
Damage Fee       :     $25.00
Cancellation Fee :      $0.00
----------------------------------------
TOTAL CHARGED    :    $307.00
Notes            : Minor bumper scuff
========================================

========================================
INVOICE #2       Status: BOOKED
========================================
Customer : Bob Chen (License: DL-9002 | Tel: +1-555-0199)
Vehicle  : [VAN] Ford Transit (VN-303)
Period   : [2026-08-03, 2026-08-10) (7 day(s))
Odometer : 52100 km -> - km
----------------------------------------
Base Quote       :    $615.60
Security Deposit :    $350.00
Late Fee         :      $0.00
Damage Fee       :      $0.00
Cancellation Fee :      $0.00
----------------------------------------
TOTAL CHARGED    :    $615.60
========================================

Interactive error-handling excerpt:
Select option: Type (CAR/BIKE/VAN): Error: Unknown vehicle type (expected CAR, BIKE, or VAN): BADTYPE
```

---

## 11. Known Limitations
- Daily pickup/cancellation cutoffs evaluate against `00:00 UTC` on the reservation start date.
- Fixed base rates (`$60`, `$25`, `$95`) are encoded directly per polymorphic subclass (`Car`, `Bike`, `Van`) rather than overridden per vehicle SKU.

---

## 12. Testing Status
- **Built**: Yes (`maven.compiler.release=21` compiled with `JBR-25.0.2`, `-Xlint:all -Werror`, zero warnings; Checkstyle + SpotBugs `-Pquality` passed with 0 findings).
- **Run**: Yes (`--demo` weekend/weekly return invoices, scripted interactive SQLite menu with bad type recovery, and `--bogus` CLI flag error check).
- **Tested**: 3 / 3 JUnit 5 tests passed (0 failed, 0 skipped).
- **Unverified**: None.
