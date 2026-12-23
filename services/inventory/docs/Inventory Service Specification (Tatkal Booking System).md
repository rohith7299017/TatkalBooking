# Inventory Service: Project Specification

Tatkal Booking System | Service group 2 of 3 | Version 0.1 (Draft)

This document is written to be handed to an AI coding agent (such as Antigravity) and to the developers working with it. It builds on the Auth Service Specification: it reuses the same error format, correlation ID and configuration conventions, and the team's Spring Boot 4.2 setup.

## 1. Goal and scope

Build the **inventory service group**: one Spring Boot application with three modules.

- **Catalogue:** stations, trains, schedules, fares, Tatkal windows and train search.
- **Waiting room:** a virtual queue in Redis that admits users at a controlled rate and issues admission tokens.
- **Inventory:** s, confirmation, release and automatic expiry.per-seat, per-leg availability with temporary hold

This is the service where correctness under heavy concurrency matters most. **A seat-leg must never be held or booked by two bookings at once**, however many requests arrive together.

**In scope**

- Catalogue data, admin management, demo data seeding, cached search
- Seat allocation with two benchmarked locking strategies
- Hold, confirm, release and expiry of seats
- Virtual waiting room, admission tokens, queue status (polling and SSE)
- Metrics, tests, OpenAPI docs, Dockerfile, Compose integration

**Out of scope (do not build)**

- Bookings, payments, notifications, user accounts, JWT validation (the gateway does this)
- User-chosen seats or berth preference (seats are allocated automatically in v1)
- Waitlist or RAC, dynamic pricing, real railway data
- Kubernetes and AWS deployment (later phases)

## 2. Working rules for the AI agent

1. Work through the milestones in Section 13 **one at a time**. After each, run the build and tests and confirm the acceptance checks pass before moving on.
2. At the end of each milestone, explain in a few sentences what was built and why. The developers are learning locking, Redis and scheduling while building.
3. Keep code simple and readable. Add short comments for non-obvious concurrency decisions.
4. Use the same Spring Boot version as the auth-service. Do not add libraries beyond Section 4 without asking. Check official docs for versions that are compatible with this Spring Boot version (springdoc, ShedLock, Testcontainers) instead of guessing.
5. Do not change a path, request body, response body or error code defined here without asking. The gateway and booking-service depend on them.
6. Never hard-code secrets. Read them from environment variables and list them in `.env.example`.
7. The seat allocation code must use JdbcTemplate with explicit SQL, not JPA entities. JPA is used for catalogue data only.
8. If something is ambiguous or contradicts itself, ask rather than assume.
9. Make small, focused commits with clear messages.

## 3. Architecture and boundaries

One Spring Boot app, `inventory-service`, with four packages: `catalog`, `waitingroom`, `inventory` and `common`. Packages talk to each other only through service interfaces and never read each other's tables or Redis keys directly. This keeps the waiting room easy to split out later if it needs to scale on its own.

- **Storage:** MySQL schema `inventory_db` (catalogue and inventory). Redis for catalogue caching and the whole waiting room.
- **Port (local):** 8082.
- **Time:** store everything in UTC. Hold expiry always uses the database clock (`NOW()`), never the application clock.

**Trust model**

- User and admin endpoints (`/api/...`) are reached only through the gateway. They trust the `X-User-Id` and `X-User-Roles` headers the gateway sets. This service does not validate JWTs. In deployment it must not be reachable directly from the internet.
- Internal endpoints (`/internal/...`) are called only by booking-service and require the header `X-Internal-Api-Key` matching the `INTERNAL_API_KEY` environment variable. The gateway never routes `/internal/**`.

**Contract with the gateway (coordinate with its developer)**

- Route `/api/catalog/**` and `/api/queue/**` to inventory-service.
- `/api/catalog/**` is public for GET, except `/api/catalog/admin/**`.
- `/api/catalog/admin/**` and `/api/queue/admin/**` require role ADMIN. Other `/api/queue/**` paths require a logged-in user.
- The SSE endpoint needs a long response timeout and no response buffering in the gateway.

**Contract with booking-service**

- Booking calls the `/internal/...` endpoints in Section 9 and validates admission tokens (Section 11).

## 4. Technology stack

- Java 21, Maven, Spring Boot (same version as auth-service), virtual threads enabled (`spring.threads.virtual.enabled=true`)
- Spring Web, Validation, Data JPA (catalogue), JDBC (inventory hot path), Data Redis (Lettuce), Cache, Flyway with the MySQL module, MySQL driver
- Actuator with Micrometer and the Prometheus registry
- springdoc-openapi, ShedLock (JDBC provider)
- The same JWT library the auth-service uses, for signing admission tokens
- Tests: JUnit 5, Mockito, MockMvc, Awaitility, Testcontainers (MySQL 8.4 and Redis 7)
- Docker and Docker Compose

## 5. Repository layout

```
services/
  inventory/
    inventory-service/
      src/main/java/com/tatkal/inventory/
        catalog/{controller,service,repository,entity,dto}
        waitingroom/{controller,service,scheduler,redis,token}
        inventory/{controller,service,strategy,repository,scheduler}
        common/{config,security,exception,filter}
      src/main/resources/
        application.yml
        db/migration/
        redis/{join.lua,admit.lua}
      Dockerfile
      pom.xml
docs/benchmarks.md
```

## 6. Database design (inventory\_db, MySQL)

Managed only through Flyway. Hibernate runs with `ddl-auto=validate`. Timestamps are UTC DATETIME.

**Catalogue tables**

- `stations`: id, code (unique), name, city
- `trains`: id, number (unique), name, active
- `train_stops`: id, train\_id, station\_id, stop\_seq, arrival\_min, departure\_min (minutes after origin departure), distance\_km. Unique on (train\_id, stop\_seq) and on (train\_id, station\_id)
- `train_runs`: id, train\_id, run\_date, departure\_time (origin departure, TIME). Unique on (train\_id, run\_date)
- `tatkal_windows`: id, train\_run\_id, class\_code, opens\_at, closes\_at, admit\_rate\_per\_sec, status (SCHEDULED, OPEN, CLOSED). Unique on (train\_run\_id, class\_code)
- `class_fares`: class\_code (primary key), base\_fare, per\_km, tatkal\_pct

**Seat tables**

- `coaches`: id, train\_id, coach\_no, class\_code, seat\_count. Unique on (train\_id, coach\_no)
- `seats`: id, coach\_id, seat\_no, berth\_type. Unique on (coach\_id, seat\_no)

**Inventory tables**

- `seat_inventory`: one row per seat per leg. Leg k is the stretch between stop k and stop k+1.
  - Columns: train\_run\_id, seat\_id, leg\_idx, class\_code (denormalised for fast queries), status (AVAILABLE, HELD, BOOKED), booking\_id (NULL when available), hold\_expires\_at (NULL unless HELD)
  - Primary key (train\_run\_id, seat\_id, leg\_idx)
  - Check constraint: status AVAILABLE requires booking\_id and hold\_expires\_at to be NULL, and any other status requires booking\_id to be NOT NULL
  - Indexes: (train\_run\_id, class\_code, status, leg\_idx) and (booking\_id). Verify both with `EXPLAIN` and note the results in `docs/benchmarks.md`.
- `seat_holds`: booking\_id (unique), train\_run\_id, class\_code, from\_stop\_seq, to\_stop\_seq, seat\_count, status (HELD, CONFIRMED, RELEASED, EXPIRED), hold\_expires\_at, created\_at, updated\_at
- `shedlock`: name (primary key), lock\_until, locked\_at, locked\_by (standard ShedLock table)

Migrations: `V1__catalog.sql`, `V2__seats.sql`, `V3__inventory.sql`, `V4__shedlock.sql`.

**Demo dataset (assumption, configurable)**

- 3 trains on one route with 6 stations, runs for the next 7 days
- Classes SL, 3A, 2A with 2 coaches each (SL 72 seats, 3A 64, 2A 46 per coach)
- Tatkal windows: AC classes open at 10:00 and non-AC at 11:00 on the day before the run (configurable)

## 7. Public API (through the gateway)

All bodies are JSON. Dates are `YYYY-MM-DD`. Stops are referred to by `stop_seq` numbers.

**Catalogue (public GET)**

- `GET /api/catalog/stations?q=`: station search by name or code, max 20 results
- `GET /api/catalog/trains/search?from=<code>&to=<code>&date=<date>`: for each matching train run returns `trainRunId`, `trainNumber`, `trainName`, `runDate`, `fromStopSeq`, `toStopSeq`, departure and arrival times, `durationMinutes`, and a `classes` list. Each class has `classCode`, `availableSeats` (approximate), `fare` (per passenger, total including Tatkal charge) and `window` (`status`, `opensAt`, `closesAt`).
- `GET /api/catalog/train-runs/{trainRunId}`: the run with its stops and windows
- `GET /api/catalog/train-runs/{trainRunId}/seatmap?classCode=&fromStop=&toStop=` (Should have): coaches and seats, each with an `available` flag for the segment

Search and availability results are cached in Redis (cache-aside). Static data is cached for 10 minutes and availability counts for 10 seconds. Availability is approximate and the hold operation is always authoritative.

**Waiting room (authenticated)**

- `POST /api/queue/join` with `trainRunId` and `classCode`: joins the queue. Idempotent: if the user is already queued or admitted, the current status is returned. Before the window opens it returns 409 WINDOW\_NOT\_OPEN with `opensAt` in `details`.
- `GET /api/queue/status?trainRunId=&classCode=`: returns `state` (NOT\_IN\_QUEUE, WAITING, ADMITTED), `position` (1-based), `queueLength`, `estimatedWaitSeconds`, and when admitted `admissionToken` and `admissionExpiresAt`.
- `GET /api/queue/stream?trainRunId=&classCode=` (Should have): Server-Sent Events with the same body as status every 2 seconds, a heartbeat comment every 15 seconds, closing once the user is admitted or leaves.
- `DELETE /api/queue/leave?trainRunId=&classCode=`: leaves the queue. Always 204.

The user ID always comes from the `X-User-Id` header, never from the request body.

## 8. Admin API (role ADMIN, through the gateway)

All paths are under `/api/catalog/admin` unless stated.

- Stations: `POST /stations`, `PUT /stations/{id}`, `DELETE /stations/{id}`
- Trains with stops: `POST /trains`, `PUT /trains/{id}`
- Coaches: `POST /trains/{id}/coaches` with `coachNo`, `classCode`, `seatCount` (also creates the seats)
- Runs: `POST /train-runs` with `trainId`, `runDate`
- Windows: `POST /train-runs/{id}/windows` with `classCode`, `opensAt`, `closesAt`, `admitRatePerSec`; `POST /windows/{id}/open-now`; `POST /windows/{id}/close-now`
- Fares: `PUT /class-fares/{classCode}`
- Inventory: `POST /train-runs/{id}/generate-inventory` creates seat\_inventory rows for all seats and legs. Idempotent, using batch inserts.
- Demo data (dev profile only): `POST /demo-data/seed` and `POST /demo-data/reset`. Reset sets every seat AVAILABLE, clears `seat_holds` and deletes all `wr:*` Redis keys.
- Live metrics: `GET /api/queue/admin/metrics?trainRunId=&classCode=` returns queue length, admitted count, active holds and booked seats.

## 9. Internal API (booking-service only)

All require `X-Internal-Api-Key`. All operations are idempotent on `bookingId`.

- `POST /internal/inventory/holds` with `bookingId`, `trainRunId`, `classCode`, `fromStopSeq`, `toStopSeq`, `seatCount` (1 to 4) and optional `holdSeconds` (default 300, max 600). Returns 201 with `bookingId`, `holdExpiresAt` and `seats` (each with `seatId`, `coachNo`, `seatNo`, `berthType`). Errors: 409 INSUFFICIENT\_SEATS, 400 INVALID\_SEGMENT, 409 HOLD\_NOT\_ACTIVE if the bookingId was already released or expired.
- `POST /internal/inventory/holds/{bookingId}/confirm`: turns a live hold into a booked allocation. 200 if already confirmed. Errors: 409 HOLD\_EXPIRED, 404 HOLD\_NOT\_FOUND.
- `POST /internal/inventory/holds/{bookingId}/release`: frees the seats of a held or confirmed booking (this is also how a cancellation releases seats). Always 204.
- `GET /internal/inventory/holds/{bookingId}`: current hold status and seats, for crash recovery and reconciliation.
- `GET /internal/catalog/fare?trainRunId=&classCode=&fromStop=&toStop=`: per-passenger fare as `base`, `tatkalCharge`, `total` in INR.
- `GET /internal/catalog/windows?trainRunId=&classCode=`: window `status`, `opensAt`, `closesAt`.

**Fare rule:** distance = distance\_km of the destination stop minus the origin stop. Base = base\_fare + per\_km multiplied by distance. Tatkal charge = base multiplied by tatkal\_pct divided by 100. Use BigDecimal with 2 decimal places.

## 10. Seat allocation design

**Segments.** A journey from stop `from` to stop `to` (from less than to) uses legs `from` to `to - 1`. A seat is eligible only if every one of those legs is AVAILABLE. A seat can be sold to different bookings for non-overlapping legs.

**Rules**

1. All or nothing: either all `seatCount` seats are held, or none.
2. Each allocation runs in one short transaction at `READ_COMMITTED` isolation, with no remote calls inside.
3. Idempotent on `bookingId`. If a `seat_holds` row exists and is HELD or CONFIRMED, return it. A concurrent duplicate request that hits the unique constraint re-reads and returns the existing hold.
4. Seats are chosen in a deterministic order (lowest seat\_id first) in v1.
5. Hold expiry is stored as `DATE_ADD(NOW(), INTERVAL ? SECOND)` using the database clock.

**Algorithm (both strategies)**

1. Find candidate seats without locking: seats of the class whose legs in range are all AVAILABLE (`GROUP BY seat_id HAVING COUNT(*) = legCount`, ordered, limited to seatCount x 10).
2. For each candidate, lock its rows in the range, ordered by leg\_idx (a consistent order avoids deadlocks): `SELECT ... FOR UPDATE` (strategy `BLOCKING_LOCK`) or `SELECT ... FOR UPDATE SKIP LOCKED` (strategy `SKIP_LOCKED`). If the number of AVAILABLE rows returned equals legCount, mark them HELD with the bookingId and expiry. Otherwise skip this seat.
3. Stop once seatCount seats are held. If candidates run out, fetch more (up to 3 rounds), then roll back everything and return INSUFFICIENT\_SEATS.
4. Insert the `seat_holds` row (status HELD) in the same transaction.

The strategy is chosen by the `ALLOCATION_STRATEGY` setting. Both implement one `SeatAllocationStrategy` interface.

**Confirm.** In one transaction: set `seat_holds` to CONFIRMED where `status='HELD' AND hold_expires_at > NOW()`. If no row changed, return 200 if it is already CONFIRMED, otherwise 409 HOLD\_EXPIRED or 404. Then set the seat\_inventory rows from HELD to BOOKED and clear `hold_expires_at`. The conditional update on `seat_holds` is what makes confirm and expiry mutually exclusive.

**Release.** Set `seat_holds` to RELEASED where status is HELD or CONFIRMED. If a row changed, set all seat\_inventory rows of that booking back to AVAILABLE with NULL booking\_id and hold\_expires\_at. If nothing changed, do nothing.

**Expiry sweeper.** Every 5 seconds, guarded by ShedLock: select up to 200 holds with `status='HELD' AND hold_expires_at < NOW()` using `FOR UPDATE SKIP LOCKED`, set each to EXPIRED with a conditional update, and free its seat rows. The booking-service also releases on its own timeout, and every operation is safe to repeat.

**Connection pool.** Start with HikariCP maximum pool size 30 and tune it during load testing.

## 11. Waiting room design

**Redis keys (prefix `wr:`)**

- `wr:seq:{run}:{class}`: counter. `INCR` gives each joiner a strictly increasing number.
- `wr:queue:{run}:{class}`: sorted set. Member is the userId, score is the sequence number, so order is strictly first come, first served.
- `wr:admitted:{run}:{class}:{userId}`: the admission token, with a TTL equal to the token lifetime.

**Join (Lua script `join.lua`, atomic).** If the admitted key exists, return ADMITTED. Otherwise take a sequence number, add the user with `ZADD NX`, and return the position from `ZRANK`. Joining twice never changes a user's place.

**Admission tick (every second, configurable, guarded by ShedLock).** For each window with status OPEN, take up to `admit_rate_per_sec` users from the front of the queue. Generate their tokens in Java first, then run one Lua script (`admit.lua`) that, for each user, only if `ZREM` removed the member, sets the admitted key with its TTL. Doing this in one script means no user can be removed from the queue without receiving a token.

**Window status job (every second, ShedLock).** SCHEDULED becomes OPEN at `opens_at`, and OPEN becomes CLOSED at `closes_at`. Admin open-now and close-now override this.

**Admission token.** A signed JWT (HS256) with claims `iss`=`tatkal-inventory`, `sub`=userId, `trainRunId`, `classCode`, `jti`, `iat`, `exp`. Default lifetime 5 minutes. The secret comes from `ADMISSION_TOKEN_SECRET` (at least 32 bytes) and is shared only with booking-service. Booking validates the signature, expiry, and that the claims match the request. After expiry the user must rejoin the queue.

**Redis failure.** Queue endpoints return 503 WAITING\_ROOM\_UNAVAILABLE. Catalogue search falls back to the database, and inventory operations keep working because they never use Redis.

**Stretch:** slow the admission rate when many admitted users are still holding seats.

## 12. Error format and codes

Every error uses the same shape as the auth-service: `timestamp`, `status`, `code`, `message`, `path`, `correlationId`, `details`. The `X-Correlation-Id` header is read into MDC and echoed in the response. Never expose stack traces or SQL errors.

Codes: `VALIDATION_FAILED` (400), `INVALID_SEGMENT` (400), `UNAUTHORIZED_INTERNAL` (401), `FORBIDDEN` (403), `NOT_FOUND` (404), `HOLD_NOT_FOUND` (404), `WINDOW_NOT_OPEN` (409), `WINDOW_CLOSED` (409), `INSUFFICIENT_SEATS` (409), `HOLD_EXPIRED` (409), `HOLD_NOT_ACTIVE` (409), `WAITING_ROOM_UNAVAILABLE` (503), `INTERNAL_ERROR` (500).

## 13. Milestones and acceptance checks

**M1. Scaffolding**

- Learn first: Compose with several services, Actuator.
- Build the app, `inventory_db` and Redis in Compose, the error handler, correlation ID filter, gateway-header filter and internal API key filter.
- Acceptance: `/actuator/health` is UP, a request to `/internal/...` without the key returns 401.

**M2. Schema and catalogue admin**

- Learn first: Flyway, Spring profiles.
- Migrations V1 to V4, JPA entities, admin endpoints, demo data seeder.
- Acceptance: seeding creates trains, runs, coaches and windows, and the app starts with `ddl-auto=validate`.

**M3. Catalogue read APIs and caching**

- Learn first: Spring Cache with Redis, cache-aside, TTL.
- Station search, train search, run details, fare calculation, caching.
- Acceptance: the second identical search is served from Redis, and fares match the formula for a hand-checked case.

**M4. Inventory generation and availability**

- Learn first: JdbcTemplate batch updates, indexes, `EXPLAIN`.
- Generate seat\_inventory rows and implement the availability count query.
- Acceptance: generation is idempotent, and `EXPLAIN` shows the availability query using the index.

**M5. Hold, confirm, release (BLOCKING\_LOCK)**

- Learn first: ACID, isolation levels, InnoDB row locks, `SELECT ... FOR UPDATE`, ExecutorService and CountDownLatch.
- Acceptance: 500 threads request 1 seat each for 50 seats and exactly 50 succeed; a seat is sold to two bookings for non-overlapping legs but never overlapping ones; asking for 4 seats when 3 remain holds nothing; repeating a hold request returns the same seats.

**M6. SKIP\_LOCKED strategy and benchmark**

- Learn first: `SKIP LOCKED`, how to benchmark fairly.
- Add the second strategy, run the same tests on both, and record throughput and p99 latency in `docs/benchmarks.md`. Set the faster correct strategy as default.
- Acceptance: all M5 checks pass on both strategies, and the results are recorded.

**M7. Expiry sweeper**

- Learn first: `@Scheduled`, ShedLock.
- Acceptance: an unpaid hold frees its seats after the timeout; confirming after expiry returns 409; with two sweepers running, each expired hold is processed once.

**M8. Waiting room**

- Learn first: Redis sorted sets, Lua scripts, signing JWTs.
- Join, status, leave, admission tick, token issue, window status job.
- Acceptance: users are admitted strictly in join order at the configured rate; joining twice keeps the position; killing the app mid-tick loses no user (each is either still queued or holds a token); a tampered token is rejected by a test validator.

**M9. Live updates and metrics**

- Learn first: SseEmitter with virtual threads, Micrometer.
- SSE stream, admin metrics endpoint, Prometheus metrics: queue length, joins, admitted, hold results by outcome, hold duration, holds expired.
- Acceptance: 2,000 open SSE connections stay stable, and metrics appear at `/actuator/prometheus`.

**M10. Tests, docs and Docker**

- Learn first: Testcontainers, multi-stage Dockerfiles.
- Integration tests with real MySQL and Redis, OpenAPI docs, README, Dockerfile (non-root user), Compose service, gateway routes working end to end.
- Acceptance: `mvn verify` is green and a clean clone runs with one `docker compose up`.

## 14. Non-functional requirements

- **Correctness:** zero double allocations. Add a verification query (no seat-leg appears under two bookings) to the tests and README.
- **Performance (assumptions, to confirm by benchmark):** hold p99 under 500 ms at 500 concurrent clients on one instance; queue join and status p99 under 300 ms at 2,000 requests per second; cached search p95 under 200 ms.
- **Scalability:** stateless, so several instances can run. Only the scheduled jobs need coordination, which ShedLock provides.
- **Observability:** structured logs with the correlation ID, Prometheus metrics, health checks.
- **Configuration:** everything environment-specific comes from environment variables: `DB_URL`, `DB_USER`, `DB_PASSWORD`, `REDIS_HOST`, `REDIS_PORT`, `INTERNAL_API_KEY`, `ADMISSION_TOKEN_SECRET`, `HOLD_SECONDS`, `ADMISSION_TTL_SECONDS`, `ALLOCATION_STRATEGY`, `SPRING_PROFILES_ACTIVE`.

## 15. Definition of done

- All milestone acceptance checks pass and `mvn verify` is green with no skipped tests.
- The benchmark comparison is recorded in `docs/benchmarks.md`.
- No secrets in the repository, and `.env.example` lists every variable.
- A teammate can seed demo data, search for a train, join the queue, receive an admission token, and have booking-service hold and confirm seats using only the documented APIs.

## 16. Open decisions to confirm

- Admission tokens use a shared HS256 secret with booking-service. An alternative is signing with RS256 and publishing a JWKS endpoint, as the auth-service does.
- Deterministic lowest-seat-first allocation causes heavy contention on the same seats. Randomising the starting point is an optional experiment in M6.
- The numbers in Section 14 and the demo dataset sizes are starting values to tune after load testing.
- The admin paths live under `/api/catalog/admin` and `/api/queue/admin` so they do not collide with the auth-service's `/api/admin/**` route.
