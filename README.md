# Task Service

REST service (`/api/v1`) where an authenticated user manages their own tasks: create, read, list with filters and paging, change status, delete. The owner is the `sub` claim of an RS256 JWT. Data lives in PostgreSQL.

## Requirements

- Docker.
- JDK 25 only to run the tests or the app from Maven (the `./mvnw` wrapper downloads Maven).

## Run

```bash
docker compose up -d --build --wait   # PostgreSQL + the app (profile dev) on http://localhost:8080; returns once the app healthcheck passes
scripts/demo.sh                # mints a token and walks through the API, printing every curl command
docker compose down            # add -v to wipe the data
```

Swagger UI: `http://localhost:8080/swagger-ui/index.html` (Authorize, paste a token). The app does not issue tokens; mint one signed with the demo key in `dev/` (needs `bash` and `openssl`): `scripts/mint-token.sh alice Alice`.

Health: `curl localhost:8080/actuator/health/readiness`. Metrics are on the loopback-only management port 8081 (only when run with Maven; the port is not published in compose).

## Run from IDE or Maven

```bash
docker compose up -d postgres
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
```

## Tests

`./mvnw verify` (Docker must be running; integration tests use Testcontainers). JaCoCo gate: at least 80% line coverage on `task.service` and `exception`. Optional Allure report: `./mvnw allure:serve` after `verify` (needs network on first use). `verify` also runs a Checkstyle naming check (no one-letter identifiers).

`./mvnw spotless:apply` formats the code (the build fails on unformatted code).

## Configuration

| Variable | Meaning |
|---|---|
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | PostgreSQL connection (required in `prod`) |
| `APP_PUBLIC_KEY_LOCATION` | JWT verification public key, e.g. `file:/run/keys/public.pem` (required in `prod`) |
| `APP_ISSUER` | expected `iss` (required in `prod`; optional in `dev`, where empty means not checked). `aud` is not validated |

The `dev` profile defaults to local PostgreSQL `tasks`/`tasks`/`tasks`, the demo public key `dev/dev-public.pem` and enables Swagger UI. Without a profile the app does not start. Details: `docs/11-configuration.md`.

## Stack

Java 25, Spring Boot 4.2.0 (Web MVC, Security resource server, Data JPA, Actuator), Hibernate 7.4, PostgreSQL 17, Flyway 12.11, springdoc-openapi 3.2.1 (dev only), Micrometer Prometheus. Tests: JUnit 6, Mockito, Testcontainers 2.0.5, ArchUnit 1.5.1, JaCoCo 0.8.16, Allure 3.

## Layout

```
com.example.tasks
  task/, category/    api (controllers, DTOs), service, repository
  user/, idempotency/ internal: owner upsert, Idempotency-Key handling
  security/           JWT resource server configuration
  exception/          exceptions and the ProblemDetail advice
  logging/            correlation id and request log filters
  config/             typed properties, OpenAPI, Jackson, JPA auditing
dev/                  demo RSA keys (not in the jar)
scripts/              demo.sh, mint-token.sh, graceful-shutdown-check.sh
docs/                 design notes (Russian)
```
