# Architecture — 05-Budget-Tracker-App

## 1. Overview & Goals
**05-Budget-Tracker-App** is a Java 21 SQLite-backed personal & household ledger featuring hierarchical income/expense categories, multi-account cash/bank/card tracking, linked double-row transfers, idempotent recurring schedules, monthly category roll-up budgets with 80%/100% alerts, CSV column-mapped import/export, schema migrations (`v1 -> v3`), DB backups, and custom Java2D dashboard charts.

---

## 2. Chart Library Choice (`Custom Java2D` vs `JFreeChart`)
We deliberately implement dashboard charts (**category expense pie**, **monthly income vs expense bar chart**, and **cumulative net balance line**) using **pure JDK Java2D** (`DashboardChartsPanel` consuming pure computed `ReportService` DTOs) instead of pulling external `JFreeChart` dependencies:
1. Keeps runtime footprint compact (only JDK + `sqlite-jdbc`) with zero Swing/AWT library version lock-in.
2. Separates numeric geometry (`PieSlice`, `MonthlyBar`, `BalancePoint`) from rendering so unit tests validate chart totals cleanly headlessly.

---

## 3. Components & Layers

| Component | Responsibility |
| --- | --- |
| **Database & Migrator (`Database`)** | Configures SQLite (`foreign_keys = ON`, `WAL`, `busy_timeout = 5000`), applies versioned migrations (`v1` core accounts/categories/transactions -> `v2` recurring_rules & tags -> `v3` monthly budgets + transfer link index + indexes), and supports consistent file backup (`VACUUM INTO` / checkpointed copy). |
| **Core Ledger (`TransactionService`)** | Records income/expense transactions in integer `long` cents, updates & reconciles account balances atomically via linked transfers (`transfer_pair_id`), supports search/filter by date range, account, category subtree, or tags. |
| **Budgets (`BudgetService`)** | Evaluates monthly limits across hierarchical parent->child categories using recursive tree roll-ups, reporting `OK`, `WARNING_80`, and `EXCEEDED_100` alerts cleanly. |
| **Recurring Engine (`RecurringService`)** | Generates due weekly/monthly occurrences idempotently using `(rule_id, occurrence_date)` uniqueness (`UNIQUE` constraint + pre-check), clamping month-end days cleanly (e.g., day `31` -> Feb `28` or `29`). |
| **Reporting & CSV (`ReportService`, `CsvCodec`)** | Computes date-range breakdowns, running balance invariant checks (`account balance == opening + sum(tx)`), custom column-mapped CSV imports with detailed bad-row errors, and clean CSV exports. |
| **Swing Views (`BudgetFrame`, `DashboardChartsPanel`)** | Presents accounts, transactions table, budget progress bars (`80%`/`100%` alerts), CSV mapping import, and Java2D dashboard charts cleanly on the EDT. |

---

## 4. Schema Migration Chain (`v1 -> v3`)
- **`v1`**: `accounts(id, name, type, opening_cents, created_at)`, `categories(id, name, parent_id, kind)`, `transactions(id, account_id, category_id, amount_cents, tx_date, payee, note)`.
- **`v2`**: `ALTER TABLE transactions ADD COLUMN tags TEXT NOT NULL DEFAULT ''`, `ALTER TABLE transactions ADD COLUMN transfer_group_id TEXT`, `CREATE TABLE recurring_rules(...)` with `UNIQUE(rule_id, occurrence_date)` tracked on generated `transactions`.
- **`v3`**: `CREATE TABLE budgets(id, category_id, year_month, limit_cents, UNIQUE(category_id, year_month))`, lookup indexes `idx_tx_date`, `idx_tx_account`, and `PRAGMA user_version = 3`.

---

## 5. Error & Concurrency Strategy
- All mutating SQL operations execute explicitly inside `conn.setAutoCommit(false)` with commit/rollback cleanup and `PreparedStatement` parameters only (zero interpolated SQL).
- Money arithmetic strictly uses signed `long` cents via immutable `Money` helpers, preserving zero-sum across linked transfer pairs.
- Known limit: live interactive clicks across Swing forms are verified cleanly on core services + EDT window smoke mount (`UNVERIFIED` for manual mouse clicks across every modal).
