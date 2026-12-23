# Seat Allocation Benchmarks & SQL Plan Verification

> **Status:** Docker & live API tests are intentionally deferred (per user request). Run the commands below with Docker Desktop running to populate actual throughput and p99 latency numbers for your machine.

## Strategies compared

Both strategies implement `SeatAllocationStrategy` inside a `READ_COMMITTED` transaction using explicit `JdbcTemplate` SQL (no JPA entities) and lock rows ordered by `leg_idx` ascending to avoid deadlocks:

| Strategy | SQL Locking Clause | Default | Expected behaviour under 500-thread contention |
|---|---|---|---|
| `BLOCKING_LOCK` | `SELECT leg_idx ... FOR UPDATE` | No | Threads queue behind the first hot seat rows; higher tail latency and lock waits. |
| `SKIP_LOCKED` | `SELECT leg_idx ... FOR UPDATE SKIP LOCKED` | **Yes** | Competing threads immediately skip contended seat rows and grab other free seats. |

Configure via environment variable `ALLOCATION_STRATEGY=SKIP_LOCKED` or `ALLOCATION_STRATEGY=BLOCKING_LOCK`.

## Benchmark results (fill in after running Docker tests)

Workload: 500 concurrent virtual threads contending for 50 seats on a 4-stop (3-leg) run (`SeatAllocationIntegrationTest`).

| Strategy | Succeeded | Rejected (`INSUFFICIENT_SEATS`) | Double allocations | Throughput (req/s) | p50 (ms) | p95 (ms) | p99 (ms) |
|---|---|---|---|---|---|---|---|
| `BLOCKING_LOCK` | _pending_ | _pending_ | _pending (target: 0)_ | _pending_ | _pending_ | _pending_ | _pending_ |
| `SKIP_LOCKED` | _pending_ | _pending_ | _pending (target: 0)_ | _pending_ | _pending_ | _pending_ | _pending_ |

## `EXPLAIN` verification queries

Run against `inventory_db` after seeding demo data to verify both indexes in `V3__inventory.sql`:

```sql
-- Should use idx_seat_inv_avail (train_run_id, class_code, status, leg_idx)
EXPLAIN
SELECT seat_id
FROM seat_inventory
WHERE train_run_id = 1
  AND class_code = '3A'
  AND status = 'AVAILABLE'
  AND leg_idx >= 1
  AND leg_idx < 4
GROUP BY seat_id
HAVING COUNT(*) = 3;

-- Should use idx_seat_inv_booking (booking_id)
EXPLAIN
SELECT seat_id, leg_idx, status
FROM seat_inventory
WHERE booking_id = 10001;
```

## Zero double-allocation invariant query

Must always return `0` rows:

```sql
SELECT train_run_id, seat_id, leg_idx, COUNT(*) AS row_count, COUNT(DISTINCT booking_id) AS bookings
FROM seat_inventory
WHERE status <> 'AVAILABLE'
GROUP BY train_run_id, seat_id, leg_idx
HAVING COUNT(*) > 1 OR COUNT(DISTINCT booking_id) > 1;
```

## How to run the benchmark & Testcontainers tests

```bash
cd services/inventory/inventory-service
./mvnw verify -DALLOCATION_STRATEGY=BLOCKING_LOCK
./mvnw verify -DALLOCATION_STRATEGY=SKIP_LOCKED
```
