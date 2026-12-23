# Inventory Service (`inventory-service`)

Service group 2 of 3 for the **Tatkal Booking System**, built with Spring Boot `4.2.0`, Java 21 (virtual threads), MySQL 8.4, Redis 7, Flyway, ShedLock, Micrometer/Prometheus, Nimbus JOSE+JWT, and springdoc-openapi.

## Architecture & module boundaries

Packages talk to each other only through service interfaces and never query another module's tables or Redis keys directly:

- `catalog`: stations, trains, stops, runs, Tatkal windows, class fares, cached search, seatmap, and `dev`-only demo seeder. Exposes `CatalogWindowService` and `CatalogSegmentService`.
- `inventory`: `JdbcTemplate`-only seat inventory generation, availability counts, `BLOCKING_LOCK` and `SKIP_LOCKED` allocation strategies, hold/confirm/release lifecycle, and ShedLock expiry sweeper. Exposes `InventoryService`.
- `waitingroom`: Redis sorted-set virtual queue with atomic `join.lua` and `admit.lua`, HS256 admission tokens (Nimbus JOSE+JWT), ShedLock window-status and admission-tick schedulers, virtual-thread SSE stream, and admin metrics. Exposes `WaitingRoomService`.
- `common`: `ApiError` matching `auth-service`, `CorrelationIdFilter`, `InternalApiKeyFilter` (constant-time), `GatewayHeaderFilter`, typed Jackson 3 Redis `CacheConfig` (10m static / 10s availability + DB fallback), `SchedulingConfig` (ShedLock JDBC provider using DB time), `InventoryMetrics`, and `OpenApiConfig`.

## Status (Milestones M1–M10 implemented)

| Milestone | Scope | Status |
|---|---|---|
| M1 | Scaffolding, Compose, filters, Actuator, error handler | Implemented |
| M2 | Flyway `V1`–`V4`, JPA entities (`ddl-auto=validate`), admin APIs, demo seeder | Implemented |
| M3 | Catalogue read APIs, fare formula, Redis cache-aside (10m / 10s) with DB fallback | Implemented |
| M4 | Idempotent batch inventory generation & indexed availability query | Implemented |
| M5 | Hold, confirm, release with `BLOCKING_LOCK` (`FOR UPDATE`), `READ_COMMITTED` | Implemented |
| M6 | `SKIP_LOCKED` strategy (default), `ALLOCATION_STRATEGY` switch, [docs/benchmarks.md](docs/benchmarks.md) | Implemented |
| M7 | ShedLock expiry sweeper (`inventory_hold_expiry_sweeper`, batch 200, DB clock) | Implemented |
| M8 | Waiting room Redis sorted sets, `join.lua` / `admit.lua`, HS256 JWT tokens, schedulers | Implemented |
| M9 | Virtual-thread SSE `/api/queue/stream`, admin metrics, Prometheus metrics | Implemented |
| M10 | Testcontainers suites, OpenAPI, multi-stage non-root `Dockerfile`, Compose, README | Implemented (Docker & live API tests pending Docker Desktop) |

## API summary

### Public catalogue (`GET`, no auth)
- `GET /api/catalog/stations?q=` (max 20)
- `GET /api/catalog/trains/search?from=<code>&to=<code>&date=<YYYY-MM-DD>`
- `GET /api/catalog/train-runs/{trainRunId}`
- `GET /api/catalog/train-runs/{trainRunId}/seatmap?classCode=&fromStop=&toStop=`

### Waiting room (authenticated via gateway `X-User-Id`)
- `POST /api/queue/join` `{ "trainRunId": 1, "classCode": "3A" }`
- `GET /api/queue/status?trainRunId=&classCode=`
- `GET /api/queue/stream?trainRunId=&classCode=` (SSE: status every 2s, heartbeat every 15s, closes on admit/leave)
- `DELETE /api/queue/leave?trainRunId=&classCode=` (204)

### Admin (`X-User-Roles` contains `ADMIN`)
- `/api/catalog/admin/stations`, `/trains`, `/trains/{id}/coaches`, `/train-runs`, `/train-runs/{id}/windows`, `/windows/{id}/open-now`, `/windows/{id}/close-now`, `/class-fares/{classCode}`, `/train-runs/{id}/generate-inventory`
- Dev profile only: `POST /api/catalog/admin/demo-data/seed`, `POST /api/catalog/admin/demo-data/reset`
- `GET /api/queue/admin/metrics?trainRunId=&classCode=`

### Internal (`booking-service` only, requires `X-Internal-Api-Key`)
- `POST /internal/inventory/holds` (201, idempotent on `bookingId`)
- `POST /internal/inventory/holds/{bookingId}/confirm` (200, idempotent)
- `POST /internal/inventory/holds/{bookingId}/release` (204, idempotent)
- `GET /internal/inventory/holds/{bookingId}` (200)
- `GET /internal/catalog/fare?trainRunId=&classCode=&fromStop=&toStop=`
- `GET /internal/catalog/windows?trainRunId=&classCode=`

### Observability & docs
- `GET /actuator/health`, `GET /actuator/prometheus`
- `GET /swagger-ui.html`, `GET /v3/api-docs`

## Quick start (Docker Compose)

1. Copy `.env.example` to `.env` and fill in secrets (`MYSQL_ROOT_PASSWORD`, `MYSQL_PASSWORD`, `INTERNAL_API_KEY`, `ADMISSION_TOKEN_SECRET` >= 32 bytes).
2. Start the stack:
   ```bash
   docker compose up --build
   ```
3. Seed demo data (`dev` profile):
   ```bash
   curl -X POST http://localhost:8082/api/catalog/admin/demo-data/seed \
     -H "X-User-Id: 1" -H "X-User-Roles: ADMIN"
   ```

## Gateway contract notes

- Route `/api/catalog/**` and `/api/queue/**` to `http://localhost:8082` (never route `/internal/**`).
- `/api/catalog/**` GET is public (except `/api/catalog/admin/**`).
- `/api/catalog/admin/**` and `/api/queue/admin/**` require role `ADMIN`; other `/api/queue/**` routes require an authenticated user.
- Configure long response timeout and disable response buffering for `/api/queue/stream` (SSE).

## Consistency verification SQL

```sql
SELECT train_run_id, seat_id, leg_idx, COUNT(*) AS row_count, COUNT(DISTINCT booking_id) AS bookings
FROM seat_inventory
WHERE status <> 'AVAILABLE'
GROUP BY train_run_id, seat_id, leg_idx
HAVING COUNT(*) > 1 OR COUNT(DISTINCT booking_id) > 1;
```

## Running tests

- Unit, MockMvc & serialization tests (no Docker required):
  ```bash
  cd inventory-service
  ./mvnw -Dtest="*Test,!*IntegrationTest" test
  ```
- Full Testcontainers integration, concurrency & benchmark suite (requires Docker Desktop):
  ```bash
  cd inventory-service
  ./mvnw verify
  ```
