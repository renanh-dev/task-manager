# Task Manager API

A secure REST API for managing personal tasks, built with **Java 21** and **Spring Boot**. Users register, log in with short-lived JWT access tokens, and manage their own tasks. Behind that sits the infrastructure a real service needs: rotating refresh tokens, rate limiting, soft deletes with scheduled cleanup, database migrations, observability and CI.

![Build and Test](https://github.com/renanh-dev/task-manager/actions/workflows/build.yml/badge.svg)

## Highlights

- **JWT authentication with refresh token rotation.** Access tokens are short-lived. Refresh tokens are stored only as SHA-256 hashes, are single-use, and carry both a sliding and an absolute expiry. Reusing a revoked token is treated as theft and revokes all of that user's sessions.
- **Ownership-based authorization.** Users can only see and change their own tasks.
- **Rate limiting** with Bucket4j: per-user limits for authenticated requests, per-IP limits for anonymous requests, and a stricter limit on token refresh.
- **Soft delete, then hard delete.** Deleted users and tasks are hidden immediately (`@SQLRestriction`) and permanently removed by a nightly batched job after a retention period.
- **Optimistic locking** (`@Version`) on tasks to catch concurrent updates.
- **Versioned schema** managed by Flyway, with Hibernate set to `validate` so the entities and database cannot silently drift apart.
- **Observability.** Structured logs with request-scoped MDC context, plus traces, metrics and logs exported over OpenTelemetry to a local Grafana stack.
- **Tested against a real database.** About 75 unit and integration tests, with integration tests running on PostgreSQL via Testcontainers.
- **Containerized.** Multi-stage Dockerfile, non-root runtime user, and a Compose file with health checks and separated networks.

## Tech stack

| Area | Tools |
| --- | --- |
| Language / framework | Java 21, Spring Boot 4 (Web MVC, Data JPA, Security, Validation, Actuator) |
| Database | PostgreSQL 16, Flyway |
| Auth | Spring Security, JJWT |
| Caching / rate limiting | Caffeine, Bucket4j |
| API docs | springdoc-openapi (Swagger UI) |
| Observability | Micrometer, OpenTelemetry, Grafana `otel-lgtm`, Logstash Logback encoder |
| Testing | JUnit 5, Mockito, Spring Boot Test, Testcontainers |
| Build / CI / deploy | Maven, Docker, Docker Compose, GitHub Actions |

## Getting started

### Prerequisites

- Docker and Docker Compose
- Java 21 (only if you want to run the tests or build outside Docker)

### 1. Configure environment variables

```bash
cp .env.example .env
```

Then fill in the values in `.env`. The file explains how to generate each one. In short:

```bash
# JWT signing secret (Base64, 256-bit)
openssl rand -base64 32

# BCrypt hash for the seeded admin account
htpasswd -bnBC 10 "" 'YourAdminPassword1' | tr -d ':\n'
```

Wrap the BCrypt hash in **single quotes** in `.env` so Docker Compose does not try to expand the `$` characters.

### 2. Start everything

```bash
docker compose up --build
```

This starts the API, PostgreSQL and the Grafana observability stack. Flyway applies the migrations automatically on startup.

| Service | URL |
| --- | --- |
| API | http://localhost:8080 |
| Swagger UI (`dev` profile only) | http://localhost:8080/swagger-ui/index.html |
| Grafana | http://localhost:3000 (credentials from your `.env`) |
| Health check | http://localhost:8080/actuator/health |

Set `SPRING_PROFILES_ACTIVE=dev` for local use. The `prod` profile turns off Swagger and reduces logging and trace sampling.

### 3. Try it out

```bash
# Register
curl -X POST http://localhost:8080/api/auth/register \
  -H "Content-Type: application/json" \
  -d '{"username":"alice","email":"alice@example.com","password":"Password123"}'

# Log in (returns an access token and a refresh token)
curl -X POST http://localhost:8080/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{"identifier":"alice","password":"Password123"}'

# Create a task
curl -X POST http://localhost:8080/api/tasks \
  -H "Authorization: Bearer <accessToken>" \
  -H "Content-Type: application/json" \
  -d '{"title":"Write the README","description":"Finally"}'
```

You can also use the **Authorize** button in Swagger UI to paste an access token and call every endpoint from the browser.

## API overview

All endpoints live under `/api`. Everything except the auth endpoints requires `Authorization: Bearer <accessToken>`.

### Auth

| Method | Endpoint | Description |
| --- | --- | --- |
| POST | `/api/auth/register` | Create an account |
| POST | `/api/auth/login` | Log in with a username or email as `identifier`, receive access and refresh tokens |
| POST | `/api/auth/refresh` | Exchange a refresh token for a new pair (the old one is revoked) |
| DELETE | `/api/auth/logout` | Revoke the given refresh token |
| DELETE | `/api/auth/logout/all` | Revoke all of the current user's refresh tokens |

### Tasks

| Method | Endpoint | Description |
| --- | --- | --- |
| POST | `/api/tasks` | Create a task |
| GET | `/api/tasks` | List your tasks (paginated) |
| GET | `/api/tasks/filter?title=&status=` | Filter by title and/or status (`TODO`, `IN_PROGRESS`, `DONE`) |
| GET | `/api/tasks/{id}` | Get one task |
| PATCH | `/api/tasks/{id}` | Update a task |
| DELETE | `/api/tasks/{id}` | Delete a task |
| DELETE | `/api/tasks` | Delete all of your tasks |

List endpoints accept the standard `page`, `size` and `sort` parameters. The default page size is 20 and the maximum is 100.

### Users

| Method | Endpoint | Description |
| --- | --- | --- |
| GET | `/api/user/me` | Get your profile |
| PATCH | `/api/user/me` | Update your profile |
| DELETE | `/api/user/me` | Delete your account (soft delete, revokes all sessions) |

### Validation rules

- **Username:** 3 to 20 characters, letters, numbers and underscores only
- **Password:** 8 to 100 characters, with at least one uppercase letter, one lowercase letter and one number
- **Task title:** 3 to 100 characters
- **Task description:** up to 500 characters

### Rate limits

| Scope | Limit |
| --- | --- |
| Authenticated requests | 20 per minute, per user |
| Unauthenticated requests (register, login, logout) | 5 per minute, per IP |
| `POST /api/auth/refresh` | 3 per 15 minutes, per IP |

Allowed requests include an `X-Rate-Limit-Remaining` header. Rejected requests get `429 Too Many Requests` with an `X-Rate-Limit-Retry-After-Seconds` header.

## Design decisions

**Why rotate refresh tokens?** If an attacker steals a refresh token, a long-lived, reusable token would give them lasting access. Rotating on every use means a stolen token is usually detected the first time both the thief and the real user try to use it. At that point every session for that user is revoked.

**Why store only a hash of the refresh token?** A database leak should not hand out working sessions. Refresh tokens are random UUIDs, so a fast hash like SHA-256 is enough, unlike low-entropy passwords, which use BCrypt.

**Why soft delete first?** Deleting an account hides it instantly and revokes its sessions, but the data stays for a retention window (30 days by default) in case of mistakes. A nightly job at 03:00 then removes expired users, their tasks and their tokens in small batches so it never holds a long transaction.

**Why `ddl-auto=validate` plus Flyway?** The schema is defined in versioned SQL migrations, so every environment is built the same way. Hibernate only checks that the entities match, and fails if they don't.

**Why a stateless access token?** Authenticated requests need no database lookup for authentication. The cost is that a revoked or deleted user's access token stays valid until it expires, which is why it is kept short (15 minutes in the tests).

## Engineering details

- **Consistent error responses.** A global exception handler maps all failures (validation, bad credentials, expired or reused tokens, conflicts, not found, rate limits) to one JSON shape with a status, a message, per-field errors for validation failures, and a timestamp.
- **Profile caching.** `GET /api/user/me` is cached in Caffeine (up to 1,000 entries, 5-minute expiry) and evicted whenever the profile is updated or deleted, so reads stay fast without serving stale data.
- **Custom metrics.** Micrometer counters for user registrations and task creation are exported over OpenTelemetry next to the default JVM and HTTP metrics.
- **Partial updates that can't be empty.** `PATCH` requests for tasks and profiles are rejected if they contain no fields, using a cross-field validation rule.
- **Indexes that match the queries.** Tasks are indexed by owner and by `deleted_at`, and users have a partial index on `deleted_at` that only covers soft-deleted rows, which keeps the nightly cleanup query cheap.
- **Revocation that survives the error.** When refresh token reuse is detected, the "revoke all sessions" write is committed even though the request ends in an exception (`noRollbackFor` on the transaction). Without it, the rollback would undo the security response.
- **Locked-down Actuator.** Only `/actuator/health` is public. Every other Actuator endpoint requires the `ADMIN` role.
- **Safe admin seeding.** The admin account is created on startup only if the credentials are configured and no matching user exists, so restarts never create duplicates or overwrite anything.
- **Sensible Spring defaults.** `open-in-view` is disabled so lazy loading can't leak into the web layer, shutdown is graceful so in-flight requests finish, and page sizes are capped at 100.

## Known limitations

These are deliberate scope decisions, not oversights:

- **Rate limiting is in-memory** (Caffeine-backed buckets), so limits are per instance. Running several instances would need a shared store such as Redis.
- **Client IP detection** reads `X-Forwarded-For`, which is only trustworthy behind a controlled reverse proxy.
- **Access tokens are not revocable** before they expire (see the trade-off above).
- **No frontend.** This is a backend project, explored through Swagger UI or an HTTP client.

## Project structure

```
src/main/java/com/app/taskmanager/
├── controller/   REST endpoints (auth, tasks, users)
├── service/      Business logic, including the scheduled hard-delete job
├── repository/   Spring Data JPA repositories
├── entity/       JPA entities (User, Task, RefreshToken)
├── dto/          Request/response records and context objects
├── security/     Security config, JWT filter and service, refresh token service
├── ratelimit/    Bucket4j rate limiting interceptor and service
├── cache/        Caffeine cache configuration
├── logging/      MDC request filter, OpenTelemetry log appender
├── metrics/      Custom Micrometer counters
├── exception/    Custom exceptions and global error handler
└── config/       Admin seeding, OpenAPI configuration
src/main/resources/db/migration/   Flyway migrations (V1 to V6)
```

## Running the tests

```bash
./mvnw verify
```

Integration tests start a PostgreSQL container with Testcontainers, so **Docker must be running**. The same command runs in CI on every push and pull request to `main`.

## Configuration reference

| Variable | Purpose |
| --- | --- |
| `SPRING_PROFILES_ACTIVE` | `dev` or `prod` |
| `DB_PASSWORD` | PostgreSQL password |
| `JWT_SECRET` | Base64-encoded signing key |
| `JWT_EXPIRATION` | Access token lifetime in milliseconds |
| `REFRESH_TOKEN_EXPIRATION` | Sliding refresh token lifetime in milliseconds |
| `REFRESH_ABSOLUTE_EXPIRY` | Maximum total session lifetime in milliseconds |
| `ADMIN_USERNAME`, `ADMIN_EMAIL`, `ADMIN_PASSWORD_BCRYPT` | Seeds an admin account on first startup (skipped if unset) |
| `SOFT_DELETE_USERS_RETENTION_DAYS` | Days before soft-deleted users are permanently removed |
| `HARD_DELETE_BATCH_SIZE` | Users removed per transaction by the cleanup job |
| `GRAFANA_USER`, `GRAFANA_PASSWORD` | Grafana admin login |

The `ADMIN` role can access the protected Actuator endpoints. In the `dev` profile these include `caches` and `metrics`.
