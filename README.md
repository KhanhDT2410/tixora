# Tixora

Tixora is an event ticket booking assessment project. It demonstrates a Spring Boot monolith, a React single page application, Keycloak login, PostgreSQL inventory, Redis public-read caching, and RabbitMQ booking notifications.

## Stack and layout

| Area | Implementation |
|---|---|
| Backend | Java 21, Spring Boot, Maven, REST/OpenAPI |
| Frontend | React, Vite, React Router, Keycloak JS |
| Persistence | PostgreSQL 17, Flyway, Hibernate validation |
| Integrations | Redis 7, RabbitMQ 4 |
| Local deployment | Docker Compose, Nginx |

```mermaid
flowchart LR
  Browser[React SPA] -->|PKCE login| Keycloak
  Browser -->|Bearer JWT| API[Spring Boot monolith]
  API --> DB[(PostgreSQL)]
  API --> Cache[(Redis public event cache)]
  API --> Outbox[(Transactional outbox)]
  Outbox --> Broker[RabbitMQ]
  Broker --> Consumer[Deduplicating notification consumer]
  Consumer --> DB
```

Java code is organized by layer under `com.tixora.backend`: controllers validate HTTP requests, services own rules and transactions, and repositories access data. Supporting packages separate entities, DTOs, security, messaging, scheduling, configuration, and exceptions. The browser uses Authorization Code with PKCE; the backend validates bearer JWT signature, issuer, audience and expiry. PostgreSQL is authoritative for capacity and reservation decisions.

## Requirements and status

See [Phase 7 status and evidence matrix](docs/PROJECT_STATUS.md), [approved decisions](docs/DECISIONS.md), [acceptance criteria](docs/requirements/07-acceptance-criteria.md), and the preserved [assessment brief](docs/ASSESSMENT_BRIEF.md). Phase 7 records remaining sign-off evidence and limitations.

## Run locally with Docker Compose

To run the complete system, the host needs only Git and Docker Desktop with Docker Compose. Java, Maven, Node.js, and PostgreSQL are not required on the host; Compose builds and runs the backend, frontend, database, cache, message broker, and identity provider in containers. JDK 21 and Node.js 24 are only needed for the optional host-side test and frontend-development commands below.

1. Clone the repository and enter its root:

```powershell
git clone https://github.com/KhanhDT2410/tixora.git
Set-Location .\tixora
```

2. Create the local environment file:

```powershell
Copy-Item .env.example .env
```

Set every blank password in `.env` to a distinct, randomly generated local value. Do not commit `.env` or use these demo accounts outside local development. On a fresh database, Keycloak imports the realm and assigns the configured passwords to the demo users. Changing `.env` does not rotate passwords in an already initialized volume.

3. Check the configured host ports are available and validate Compose configuration:

```powershell
docker compose config --quiet
```

4. Build and start all six services:

```powershell
docker compose up -d --build --wait
docker compose ps
```

Open the SPA at `http://localhost:5173`, API at `http://localhost:8080/api/v1`, Keycloak at `http://localhost:8081`, and Swagger UI at `http://localhost:8080/swagger-ui.html`. If you changed host ports in `.env`, use those values. Local usernames are `tixora-admin`, `tixora-user-one`, and `tixora-user-two`; their passwords are the values you set in `.env`. Password grants are disabled: sign in through the browser.

Compose creates PostgreSQL databases and restricted application roles on first initialization. Flyway applies the application schema when the backend starts. Keycloak imports `infra/keycloak/tixora-realm.json` into its database on first initialization. The PostgreSQL and RabbitMQ data use named volumes. To stop containers while preserving data, use `docker compose stop`; `docker compose down` also preserves named volumes unless `-v` is supplied. Do not use `docker compose down -v` unless you explicitly intend to delete local database and broker data.

## Smoke test

With Compose running, check service health, the public API, and OpenAPI from PowerShell:

```powershell
docker compose ps
Invoke-RestMethod http://localhost:8080/api/v1/events
Invoke-RestMethod http://localhost:8080/v3/api-docs | Out-Null
```

Then use the browser UI and demo accounts to verify the role-based flow:

1. Sign in as `tixora-admin`, create a future event, and inspect its inventory.
2. Sign in in a separate browser session as `tixora-user-one`, hold tickets, confirm simulated payment, and open **My Tickets**.
3. Verify unauthenticated users can browse events, while only ADMIN can manage events and users can access only their own bookings.

The fuller role, expiry, cache, and message walkthrough is in [docs/DEMO.md](docs/DEMO.md).

## Verify

Optional: to run frontend checks on the host, install Node.js 24 and run:

```powershell
Push-Location .\tixora-frontend
npm.cmd ci
npm.cmd run build
npm.cmd audit
Pop-Location
```

Optional: with the standard Compose PostgreSQL service running and JDK 21 available on the host, run the full backend integration suite from the repository root:

```powershell
.\scripts\test-backend.ps1
```

The script creates an isolated PostgreSQL database and restricted role plus dedicated Redis and RabbitMQ containers on loopback ports. It retains the database and role for inspection, removes only the containers it created, and restores its process environment. It never targets or truncates the application database. See [Testing](docs/TESTING.md) for test coverage, preconditions, and troubleshooting.

The bounded concurrency scenario is part of `EventApiPostgresTests.fiftyConcurrentAuthenticatedUsersCannotOversell`. It sends 50 simultaneous reservation requests through the HTTP security/controller path with distinct signed USER identities against capacity 10. The test prints total requests, successes, business conflicts, retryable contention responses, unexpected responses, allocated tickets, remaining inventory, and oversell status. Reproduce it together with the full suite using `scripts/test-backend.ps1`; it is a correctness check against isolated PostgreSQL, not a throughput benchmark.

## Booking and integration behavior

The five business tables are `events`, `reservations`, `tickets`, `booking_outbox`, and `processed_messages`. Flyway owns schema changes and Hibernate validates mappings at startup. Sold and held inventory is derived from reservation rows; PostgreSQL remains the source used for every booking decision.

- A hold moves from `PENDING` to one terminal state: `CONFIRMED`, `CANCELLED`, or `EXPIRED`. It lasts five minutes. The per-user, per-event limit is four purchased plus actively held tickets. Event-first pessimistic locks serialize allocation and prevent overselling.
- Payment is simulated. Confirmation, ticket creation, and outbox insertion commit atomically; replay returns the original confirmation and ticket IDs.
- Redis caches public event lists/details for up to 30 seconds. PostgreSQL decides whether a booking can succeed. Cache failure falls back to PostgreSQL; a public read can be briefly stale.
- RabbitMQ delivery is at least once. The consumer durably de-duplicates message IDs and manually acknowledges after the database transaction. It simulates notification delivery with a log; a process crash after the deduplication commit can omit that log.
- The assessment deployment uses one backend instance. It is not configured as a multi-instance production service.

## Troubleshooting

- **A host port is already allocated:** change the corresponding `*_HOST_PORT` in `.env`, then rebuild the frontend if either the API or Keycloak public URL changed.
- **A service is unhealthy:** run `docker compose ps` and `docker compose logs <service>`; allow first startup extra time for PostgreSQL initialization, Flyway, and Keycloak realm import.
- **Realm login rejects the password after editing `.env`:** imported credentials are stored in the existing Keycloak database. Use the previously imported password or manage the local account in Keycloak; changing `.env` does not rotate it.
- **Backend test script rejects Java:** set `JAVA_HOME` to a JDK 21 installation before running the script. Test databases and roles remain for inspection; its dedicated Redis/RabbitMQ containers are cleaned up automatically.

## Reviewer walkthrough

Follow [docs/DEMO.md](docs/DEMO.md) for a short role-based walkthrough and observable database/cache/message evidence. Do not put local passwords, access tokens, or rendered Compose configuration in screenshots or logs.
