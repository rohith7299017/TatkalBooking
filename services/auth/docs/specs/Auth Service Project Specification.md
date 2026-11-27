# Auth Service: Project Specification

Tatkal Booking System | Service group 1 of 3 | Version 0.1 (Draft)

This document is written to be handed to an AI coding agent (such as Antigravity) and to the two developers working with it. It defines what to build, the exact contracts, and how to verify each step.

## 1. Goal and scope

Build the **auth service group**: an API gateway that is the single entry point for the whole system, and an auth service that handles registration, login and tokens. Other services (inventory, booking) are built later and will rely on the gateway for authentication, so the contracts in this document must stay stable.

**In scope**

- User registration and login with email and password
- JWT access tokens and rotating refresh tokens
- Role-based access (PASSENGER, ADMIN)
- Gateway routing, JWT validation, rate limiting, CORS, correlation IDs
- Flyway migrations, tests, OpenAPI docs, Dockerfiles, Docker Compose

**Out of scope (do not build)**

- Social login or acting as an OAuth2 provider
- Email verification, password reset, MFA
- Multiple roles per user, user profile pictures
- Kubernetes, Terraform, AWS deployment (later phases)
- Any inventory, booking, payment or notification logic

## 2. Working rules for the AI agent

1. Work through the milestones in Section 11 **one at a time**. After each milestone, run the build and tests and confirm the acceptance checks pass before starting the next.
2. Keep code simple and readable. The team is learning Spring Security, JWT and Spring Cloud Gateway while building, so add short comments that explain non-obvious security decisions.
3. Do not add libraries beyond those listed in Section 4 without asking first.
4. Do not change an endpoint path, request body, response body or error code defined here without asking. Other services will depend on them.
5. Never hard-code secrets, keys or passwords. Read them from environment variables. Commit only `.env.example`.
6. Check official documentation for current versions and compatibility instead of guessing. In particular, use the Spring Cloud release train that matches the chosen Spring Boot version.
7. If something in this document is ambiguous or contradicts itself, ask rather than assume.
8. Make small, focused commits with clear messages.

## 3. Architecture

Two separate Spring Boot applications live under one folder, `services/auth/`:

- **api-gateway** (Spring Cloud Gateway, reactive): routes requests, validates JWTs, rate limits, adds correlation IDs.
- **auth-service** (Spring MVC): owns users and refresh tokens, issues JWTs, publishes the public key set.

They are separate apps because the classic Spring Cloud Gateway is reactive (WebFlux) and cannot share one application with Spring MVC. They are built and deployed together as the "auth" service group.

Request flow:

1. Client calls the gateway on port 8080.
2. For public routes, the gateway forwards the request to the downstream service.
3. For protected routes, the gateway validates the access token using the auth-service public keys (JWKS), strips any client-supplied identity headers, adds `X-User-Id` and `X-User-Roles`, and forwards the request.
4. Downstream services trust these headers only because they are reachable only through the gateway.

Ports (local): gateway 8080, auth-service 8081, MySQL 3306, Redis 6379.

## 4. Technology stack

- Java 21, Maven (separate `pom.xml` per app)
- Spring Boot 3.5.x and the matching Spring Cloud release train (verify the compatibility matrix)
- auth-service: Spring Web, Spring Security, Spring Data JPA (Hibernate), Spring Validation, Flyway, MySQL driver, springdoc-openapi, Spring Boot Actuator, OAuth2 JOSE support for signing JWTs (Nimbus)
- api-gateway: Spring Cloud Gateway, Spring Security OAuth2 Resource Server (reactive), Spring Data Redis Reactive, Actuator
- Database: MySQL 8.4 LTS. Cache and rate limits: Redis 7
- Tests: JUnit 5, Mockito, MockMvc, WebTestClient, Testcontainers (MySQL and Redis)
- Containers: Docker, Docker Compose

## 5. Repository layout

```
tatkal/
  services/
    auth/
      api-gateway/
        src/main/java/com/tatkal/gateway/{config,filter,security,ratelimit}
        src/main/resources/application.yml
        Dockerfile
        pom.xml
      auth-service/
        src/main/java/com/tatkal/auth/{controller,service,repository,entity,dto,security,config,exception}
        src/main/resources/application.yml
        src/main/resources/db/migration/
        Dockerfile
        pom.xml
  infra/
    docker-compose.yml
    .env.example
  docs/specs/auth-service-spec.md
```

## 6. Database design (auth\_db, MySQL)

Managed only through Flyway migrations. Hibernate must run with `ddl-auto=validate`, never `update` or `create`.

**Table `users`**

- `id` BIGINT, primary key, auto increment
- `email` VARCHAR(255), NOT NULL, unique, stored lowercase
- `password_hash` VARCHAR(100), NOT NULL (BCrypt)
- `name` VARCHAR(100), NOT NULL
- `phone` VARCHAR(20), NULL
- `role` VARCHAR(20), NOT NULL, default 'PASSENGER' (values: PASSENGER, ADMIN)
- `enabled` BOOLEAN, NOT NULL, default true
- `created_at`, `updated_at` DATETIME, NOT NULL

**Table `refresh_tokens`**

- `id` BIGINT, primary key, auto increment
- `user_id` BIGINT, NOT NULL, foreign key to `users.id`
- `token_hash` CHAR(64), NOT NULL, unique (SHA-256 hex of the raw token)
- `expires_at` DATETIME, NOT NULL
- `revoked` BOOLEAN, NOT NULL, default false
- `created_at` DATETIME, NOT NULL
- Indexes on `user_id` and `expires_at`

Migrations: `V1__create_users.sql`, `V2__create_refresh_tokens.sql`.

An admin account is created at startup (dev profile only) from `ADMIN_EMAIL` and `ADMIN_PASSWORD` environment variables if it does not already exist. Public registration can never create an ADMIN.

## 7. Auth-service API

All bodies are JSON. All paths below are the paths clients use through the gateway.

### POST /api/auth/register (public)

- Request: `name` (required, 2 to 100 chars), `email` (required, valid format), `phone` (optional, 10 digits, optional +91 prefix), `password` (required)
- Password rule: at least 8 characters with at least one letter and one digit
- Success: 201 with `id`, `name`, `email`, `role`
- Errors: 400 VALIDATION\_FAILED, 409 AUTH\_EMAIL\_EXISTS

### POST /api/auth/login (public)

- Request: `email`, `password`
- Success: 200 with `accessToken`, `refreshToken`, `tokenType` (Bearer), `expiresIn` (seconds)
- Errors: 401 AUTH\_INVALID\_CREDENTIALS. Use the same error for an unknown email and a wrong password, so attackers cannot discover which emails exist.

### POST /api/auth/refresh (public)

- Request: `refreshToken`
- Behaviour: rotation. The old refresh token is revoked and a new access token and new refresh token are returned.
- Errors: 401 REFRESH\_TOKEN\_INVALID (unknown, expired or already revoked)

### POST /api/auth/logout (public)

- Request: `refreshToken`
- Behaviour: revokes the token. Always returns 204, even if the token is unknown.

### GET /api/users/me (authenticated)

- Returns the current user's `id`, `name`, `email`, `phone`, `role`, `createdAt`, using the user ID from the token.

### PUT /api/users/me (authenticated)

- Updates `name` and `phone` only. Email and role cannot be changed here.

### GET /api/admin/users (role ADMIN)

- Paged list of users (`page`, `size` parameters, max size 50). Exists mainly to prove role-based access works.
- Errors: 403 FORBIDDEN for non-admin users

### GET /.well-known/jwks.json (public)

- Returns the public key set used to verify access tokens.

### Health and docs

- `/actuator/health` is public. Swagger UI is available on auth-service in the dev profile only.

## 8. Token design

**Access token (JWT, RS256)**

- Signed with an RSA private key held by auth-service. The public key is exposed through the JWKS endpoint. The header includes `kid`.
- Claims: `iss` = `tatkal-auth`, `sub` = user ID, `email`, `roles` (array, for example \["PASSENGER"\]), `iat`, `exp`, `jti`
- Lifetime: 15 minutes (configurable)

**Refresh token**

- A random opaque string of at least 256 bits, generated with a secure random source
- Only its SHA-256 hash is stored. The raw value is shown to the client once.
- Lifetime: 7 days (configurable). Rotated on every use.

**Keys**

- The RSA key pair is loaded from environment variables or mounted PEM files. Provide a small script that generates a dev key pair, and add the key files to `.gitignore`.

## 9. Gateway specification

**Routing**

- `/api/auth/**`, `/api/users/**`, `/api/admin/**`, `/.well-known/**` route to auth-service
- Placeholder routes, configured through environment variables and disabled until those services exist: `/api/catalog/**` and `/api/queue/**` to inventory-service, `/api/bookings/**` and `/api/payments/**` to booking-service

**Security**

- Public paths (no token needed): `/api/auth/register`, `/api/auth/login`, `/api/auth/refresh`, `/api/auth/logout`, `/.well-known/jwks.json`, `/actuator/health`. A configurable list also allows public read-only catalog search later.
- Every other path requires a valid Bearer access token. Validation uses the auth-service JWKS (no shared secret).
- After validation, the gateway removes any incoming `X-User-Id` and `X-User-Roles` headers from the client, then sets them from the token. This prevents header spoofing.
- Role checks for `/api/admin/**` are enforced in both the gateway and the service.

**Rate limiting (Redis token bucket, Spring Cloud Gateway RequestRateLimiter)**

- Auth routes (register, login, refresh): keyed by client IP, 5 requests per second, burst 10
- All other routes: keyed by user ID, 20 requests per second, burst 40
- Exceeded limit: 429 with error code RATE\_LIMITED and a `Retry-After` header
- All limits come from configuration, not code
- Behaviour if Redis is down: fail open (allow the request) and log a warning

**Login lockout (Should have)**

- After 5 failed logins for the same email within 15 minutes, further login attempts for that email return 429 for the rest of the window. Counters live in Redis.

**CORS**

- Allowed origins come from configuration (default `http://localhost:5173`). Allowed methods GET, POST, PUT, DELETE, OPTIONS. Allowed headers Authorization, Content-Type, Idempotency-Key, X-Correlation-Id.

**Correlation ID**

- If a request has no `X-Correlation-Id`, the gateway generates one. It is forwarded downstream, returned in the response, and written to logs through MDC.

## 10. Error format and codes

Every error from both apps uses this shape:

```
{
  "timestamp": "2026-11-12T10:15:30Z",
  "status": 401,
  "code": "AUTH_INVALID_CREDENTIALS",
  "message": "Invalid email or password",
  "path": "/api/auth/login",
  "correlationId": "b1c2d3...",
  "details": []
}
```

Codes: `VALIDATION_FAILED` (400, with field errors in `details`), `AUTH_INVALID_CREDENTIALS` (401), `AUTH_EMAIL_EXISTS` (409), `TOKEN_INVALID` (401), `TOKEN_EXPIRED` (401), `REFRESH_TOKEN_INVALID` (401), `FORBIDDEN` (403), `RATE_LIMITED` (429), `INTERNAL_ERROR` (500). Never expose stack traces or SQL errors to clients.

## 11. Milestones and acceptance checks

**M1. Scaffolding and Compose**

- Both apps and MySQL and Redis start with `docker compose up`.
- Acceptance: `/actuator/health` returns UP on both apps.

**M2. Data layer**

- Flyway migrations, JPA entities, repositories, `ddl-auto=validate`.
- Acceptance: app starts against an empty database and creates both tables.

**M3. Register and login (password only)**

- Validation, BCrypt (strength 10 or more), global exception handler with the error format.
- Acceptance: duplicate email returns 409, weak password returns 400, wrong password returns 401, and no password appears in any log or response.

**M4. JWT issuance and JWKS**

- RS256 signing, claims as specified, JWKS endpoint.
- Acceptance: a token from login verifies against the JWKS output using an external tool such as jwt.io.

**M5. Refresh and logout**

- Rotation with hashed storage.
- Acceptance: using the same refresh token twice fails the second time, and a logged-out token cannot refresh.

**M6. Profile and admin endpoints**

- Method-level security, `/users/me`, admin listing.
- Acceptance: a PASSENGER gets 403 on the admin route, and an ADMIN gets 200.

**M7. Gateway routing and security**

- Routes, JWT validation via JWKS, identity headers, CORS, correlation ID.
- Acceptance: a protected route without a token returns 401, with a valid token reaches auth-service, and a spoofed `X-User-Id` from the client is ignored.

**M8. Rate limiting and lockout**

- Redis token bucket and login lockout.
- Acceptance: 20 rapid login requests from one IP produce 429 responses with the standard error body.

**M9. Tests and docs**

- Unit tests for services and token logic, integration tests with Testcontainers for the full register, login, refresh, logout flow, and gateway tests with WebTestClient.
- OpenAPI docs for auth-service and a README with run instructions.
- Acceptance: `mvn verify` passes for both apps.

**M10. Docker images**

- Multi-stage Dockerfile per app, non-root user, configuration only through environment variables.
- Acceptance: a clean clone runs the whole group with one `docker compose up`.

## 12. Non-functional requirements

- **Statelessness:** no server-side session. Both apps can run as several instances behind a load balancer.
- **Security:** HTTPS is terminated in front of the gateway in deployment. BCrypt for passwords, no secrets in the repo, input validation on every endpoint, generic login errors.
- **Performance (assumption):** login p95 under 300 ms at light load (BCrypt cost dominates). Gateway overhead for token validation under 20 ms.
- **Observability:** structured logs that include the correlation ID, Actuator health and metrics endpoints.
- **Configuration:** everything environment-specific comes from environment variables, with profiles `dev` and `prod`.

## 13. Definition of done

- All milestone acceptance checks pass.
- `mvn verify` is green for both apps with no skipped tests.
- No secrets in the repository, and `.env.example` lists every required variable.
- A teammate can clone the repo, copy `.env.example` to `.env`, run `docker compose up`, register, log in, refresh, and call `/api/users/me` through the gateway.

## 14. Open decisions to confirm

- Gateway and auth-service as two apps in one folder (this document assumes yes).
- RS256 with JWKS instead of a shared HS256 secret (assumed, so later services can verify tokens without sharing a secret).
- Rate limit numbers in Section 9 are starting values and will be tuned after load testing.
