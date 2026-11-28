# Architecture — 20-Hotel-Booking-System

## 1. Overview & Goals
**20-Hotel-Booking-System** implements concurrency-safe hotel reservation management over SQLite (`sqlite-jdbc`) paired with a Swing occupancy grid (`HotelBookingFrame`). Key invariants include half-open stay intervals `[checkIn, checkOut)`, seasonal + weekend + tax + discount minor-unit pricing (`Money`), exact `72:00` and `24:00` cancellation refund boundaries evaluated against an injected `Clock`, room maintenance blocking, double-booking prevention under SQLite `BEGIN IMMEDIATE` serialization, Manager vs Front-Desk RBAC, ADR/RevPAR/Occupancy analytics, invoice-equals-payments reconciliation, and live Swing occupancy visualization.

---

## 2. Concurrency & Stay Interval Invariants
- **Half-Open Night Ranges**: Stay `[checkIn, checkOut)` occupies nights `checkIn .. checkOut - 1`. Two stays `[a, b)` and `[c, d)` conflict iff `a < d && b > c`; adjacent checkout/checkin (`b == c`) is conflict-free.
- **Double-Booking Race Prevention**: Both reservation creation and date modifications execute inside SQLite `BEGIN IMMEDIATE` transactions checking overlapping `CONFIRMED`/`CHECKED_IN` reservations and `maintenance_blocks` before inserting/updating rows.

---

## 3. Core Components

| Class | Responsibility |
| --- | --- |
| `HotelException` | Domain runtime exception (`CONFLICT`, `MAINTENANCE_BLOCKED`, `UNAUTHORIZED`, `VALIDATION`, `NOT_FOUND`, `STORAGE`). |
| `Money` | Integer minor-unit currency (`long cents`) and exact `BigDecimal` percentage pricing (`HALF_EVEN`). |
| `PricingService` | Calculates itemized nightly rates (seasonal peak multipliers, weekend Fri/Sat surcharge), promo discounts, taxes, and `72h` / `24h` cancellation fee/refund tiers. |
| `Database` | SQLite WAL + FK + `10s` busy timeout schema (`rooms`, `reservations`, `maintenance_blocks`, `payments`, `PRAGMA user_version = 1`). |
| `BookingService` | Concurrency-safe reserve/modify/cancel/pay/check-in/out workflow, Manager vs Front-Desk RBAC, maintenance locks, and Occupancy/ADR/RevPAR metrics. |
| `HotelBookingFrame` | Swing `JFrame` rendering the interactive Room × Date occupancy matrix grid, booking controls, and RBAC role selector (`--demo` works headlessly). |

---

## 4. RBAC Matrix

| Action | FRONT_DESK | MANAGER |
| --- | --- | --- |
| Create/modify/cancel standard reservations & record payments | Yes | Yes |
| Apply promo discounts > 15% or waive cancellation fees | **No** | Yes |
| Create/remove room maintenance blocks | **No** | Yes |
| Adjust base nightly rates | **No** | Yes |

---

## 5. Known Limitations
- Multi-property currency conversions assume single-currency minor units (`cents`).
- Single-node SQLite `BEGIN IMMEDIATE` concurrency assumes embedded/single-hotel process deployment.
