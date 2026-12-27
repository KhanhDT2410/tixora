# Backend integration test verification

Run from the repository root with Docker Desktop running and the root Compose infrastructure already started:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\test-backend.ps1
```

If Maven is installed outside PATH or the wrapper cannot start, pass its full path:

```powershell
.\scripts\test-backend.ps1 -MavenCommand 'C:\path\to\apache-maven\bin\mvn.cmd'
```

The script requires `JAVA_HOME` to point to JDK 21 and checks that version before launching Maven. Example for a local JDK installation:

```powershell
$env:JAVA_HOME = 'C:\path\to\jdk-21'
.\scripts\test-backend.ps1
```

Compose loads the root `.env` automatically. Spring Boot and Maven do not automatically import that file. The script obtains the actual PostgreSQL port using `docker compose port postgres 5432`; it does not assume 5433 or 5434. The existing PostgreSQL service must expose one loopback binding and allow its configured local administrator connection.

Each invocation creates a uniquely named database and restricted login with a generated password. It also starts dedicated Redis and RabbitMQ containers with dynamically assigned loopback ports. The script provides PostgreSQL, Redis, and RabbitMQ test settings to Maven through process environment variables and restores their previous values afterward. The test profile requires these settings and has no application database fallback. Missing settings fail the tests.

The script runs the complete Maven test suite with `-DargLine=-Duser.timezone=UTC`, ensuring PostgreSQL JDBC uses UTC instead of a platform-specific timezone alias. Flyway applies the approved migrations to the empty database; Hibernate validates the resulting mappings. Event API tests use locally generated signed JWTs and a local test JWKS endpoint, not a real Keycloak login.

Databases and roles are retained for inspection. Containers created by the current invocation are removed in `finally`, including when Maven fails. Before removal, the script verifies each named container still has the exact ID captured when it was created. The outage tests stop and restart only these containers. Surefire results are in `tixora-backend/target/surefire-reports`. Do not set the test variables to existing application infrastructure.

Persistence and Event API tests truncate only the five business tables in the isolated test database before each test method. This keeps exact result and pagination assertions independent of execution order; no application database is used by the script.

`EventApiPostgresTests.fiftyConcurrentAuthenticatedUsersCannotOversell` submits 50 concurrent HTTP reservation requests using distinct signed USER identities against a capacity of ten. Its output reports request count, successful allocations, business conflicts, retryable lock contention, unexpected responses, final allocations, remaining inventory, and whether overselling occurred. The assertion requires that every response is success, expected business conflict, or documented retryable contention, and that allocated tickets equal successful holds and do not exceed capacity. This bounded correctness test is not a production throughput benchmark.

## Phase 5 integration verification

From the root, run the complete suite and start the standard stack:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\test-backend.ps1
docker compose config --quiet
docker compose up -d --build --wait
```

Create a local test event as ADMIN. Browse the list and detail as a guest to warm Redis. Reserve and pay as a USER in a separate session. Check the remaining count after the hold, the issued tickets, the outbox publication, and the consumer record. Substitute the actual event and reservation IDs:

```powershell
docker compose exec -T redis redis-cli --scan --pattern 'tixora:v2:eventList::*'
docker compose exec -T redis redis-cli TTL 'tixora:v2:eventDetail::<eventId>'
docker compose exec -T rabbitmq rabbitmqctl list_queues -p tixora name messages consumers
docker compose exec -T postgres psql -X -U postgres -d tixora_app -c "SELECT o.message_id, o.published_at, p.processed_at FROM booking_outbox o LEFT JOIN processed_messages p USING (message_id) WHERE o.reservation_id = '<reservationId>';"
docker compose logs backend | Select-String 'Simulated booking notification processed'
```

Read the detail page immediately before checking the TTL. Redis outage and stale inventory tests use the dedicated test Redis instance. RabbitMQ tests remove and restore a binding on the dedicated broker, stop and restart that broker, and inject a consumer processing failure to verify three attempts and dead-lettering.

RabbitMQ delivery is at least once. If the relay stops after broker confirmation and before saving `published_at`, it may send the same message ID again. The consumer commits `processed_messages` before logging and acknowledging. A crash between the commit and the simulated log can omit that log, and redelivery will still be deduplicated. Redis failures and a concurrent cache refill can leave public data stale until the TTL expires. Booking and admin inventory use PostgreSQL.

## Phase 6 frontend verification

Use Node 24 and the ignored root `.env` with the local demo credentials. Keep the browser origin on `localhost` so it matches the imported SPA client and backend CORS configuration.

### Compose

From the repository root:

```powershell
docker compose config --quiet
docker compose up -d --build --wait
```

Open `http://localhost:5173`. The default API is `http://localhost:8080/api/v1`, Keycloak is `http://localhost:8081`, and Swagger UI is `http://localhost:8080/swagger-ui.html`. Use the ports from the root `.env` if customized. Compose supplies the public API and Keycloak URLs at frontend build time. Rebuild the frontend after changing them.

### Vite on the host

Run the backend and infrastructure with `docker compose up -d --wait backend postgres keycloak redis rabbitmq`. If the Compose frontend is already running, release its port with `docker compose stop frontend`. In `tixora-frontend`, copy `.env.example` to `.env.local` if needed, set the three public values to match the root configuration, then run:

```powershell
npm.cmd ci
npm.cmd run dev
```

Run `npm.cmd run build` to verify the production build. Run `scripts/test-backend.ps1` from the repository root to verify the backend against an isolated PostgreSQL database.

### Browser checklist

1. Browse and search as a guest, open a detail page, and check pagination with more than ten matching events. Try reserving to verify the sign-in prompt returns to the event.
2. Register through Keycloak and verify USER navigation. Sign in with the local ADMIN account in a separate browser session. Create an event at 09:00 Vietnam time, verify 02:00 UTC in the API and 09:00 in the UI, edit an event, and check all four inventory counts.
3. As USER, reserve tickets and reload checkout partway through the hold. Verify the countdown continues, complete simulated payment, then check My Tickets and refresh its nested URL. Verify an ADMIN-only account cannot book and a USER-only account cannot manage events.
4. With a separate USER, open the first user's checkout URL. Verify access is denied. Create a new hold and cancel it. Create another and let it expire without paying. Check the terminal status, unavailable payment, and inventory release.
5. As ADMIN, try reducing capacity below allocated tickets and check the validation message. As USER, make an authenticated request near token expiry and verify a Keycloak refresh request precedes the API request. Sign out and reopen a protected route to verify the sign-in prompt.
6. Open a sold-out event and an event that has started. Verify the detail page explains why tickets cannot be reserved.

## Browser regression checks for event fixes

From `tixora-frontend`, run `npm run dev` and open `/test/review.html` on the local Vite origin. This development-only page uses in-memory routing, a simulated browser clock, mock authentication and mock Fetch responses. It never submits a real reservation. Wait about 16 seconds for PASS or a failure message. The checks cover a 12-second response, an advanced device clock, uncertain reservation recovery after a failed status check, stale admin edits and preservation of fractional seconds. Use the regular application for live identity and integration checks.
