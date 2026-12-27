# Tixora Project Status

## Current phase

**Phase 7 — Final Testing, Quality Assurance & Delivery.** Implementation for Phases 1–6 is present. Phase 7 verification is in progress; see the evidence matrix and open items below. A phase is not declared complete until its listed acceptance evidence is recorded.

## Frontend redesign

The owner accepted Phase B. Phase C updates public discovery and event details and awaits review. The production build passed. Edge checks against the local stack covered name search and clear, pagination size and previous page, empty results, keyboard navigation, direct event links, login and a real three-ticket reservation for local test event 4. A subsequent request for four tickets returned the cumulative-limit error. Across a ten-second refresh the new UI retained the focused card and the selected quantity of three; the baseline lost focus and reset the quantity. A simulated connection failure kept repeat submission disabled across polling. A live temporarily-unavailable event and forward pagination with a full first page remain unverified. Screenshots are in `review/phase-c/`.

Phase B shared styling is implemented on `ui/phase-b-foundation` and awaits owner review. The production build passed. Edge headless checks at 390 and 1440 px passed for guest navigation, retry after a simulated API error, next-page navigation, page-size reset and horizontal overflow. Authenticated browser sessions, live API flows and full visual regression remain unverified for this change.

## Requirements and verification matrix

| Requirement | Implementation | Verification evidence | Status |
|---|---|---|---|
| Public event discovery, pagination, search, event details and derived ticket availability | `EventController`, `EventService`, frontend event pages | `EventApiPostgresTests` covers available, temporarily unavailable, and sold-out states; Redis integration covers expiry invalidation and PostgreSQL fallback; Compose smoke verified the public API | Verified |
| ADMIN event creation, edits, inventory and capacity rules | `AdminEventController`, `EventService`, admin pages | Event API tests, capacity contention test, Phase 6 browser create/edit/inventory/capacity conflict | Verified |
| OIDC registration/login/logout, roles, bearer JWT validation and ownership | Keycloak realm export, SPA Keycloak client, Spring Security | Local Keycloak PKCE browser flow and authorization tests; signed test JWT coverage for token rejection and ownership | Verified for local assessment setup |
| Booking holds, five-minute expiry, four-ticket rule, cancellation, simulated payment, reservation recovery and tickets | `BookingService`, reservation scheduler, `/me/reservations`, checkout and My Reservations | 32-test isolated PostgreSQL suite covers expiry boundaries, owner isolation, idempotent confirmation and concurrency; frontend build and Compose smoke passed | Verified |
| No oversell and safe booking/payment races | Event-first pessimistic locking and transactional services | Two-user and same-user contention tests, confirmation replay, cancellation/confirmation race, capacity update race | Verified |
| Redis public list/detail cache, TTL, invalidation and database fallback | `PublicEventCache`, after-commit invalidation events | `RedisPublicEventIntegrationTests` covers TTL, rollback/commit, unavailable Redis and authoritative PostgreSQL inventory; standard-stack browser data inspection in Phase 5 | Verified |
| RabbitMQ outbox, durable delivery, consumer de-duplication and retry/DLQ | Outbox relay, publisher, manual-ack listener, processed-message store | `RabbitBookingIntegrationTests` covers duplicate ID, unrouteable delivery, broker outage recovery, three attempts and dead-lettering; listener ACK occurs after committed processing | Verified by automated integration tests |
| Required frontend screens, My Reservations recovery, and server-relative countdown | React/Vite pages, My Reservations and checkout timers | Production frontend build passed; existing Phase 6 browser evidence covers checkout reload/countdown; root Compose frontend/API/OpenAPI smoke passed. Manual My Reservations browser flow remains to be demonstrated. | Verified in build/API; browser flow pending |
| Schema migration, Compose stack and API documentation | Flyway, root `compose.yaml`, Springdoc | Prior Compose startup/build and Spring schema validation evidence; Phase 7 clean project startup still pending | Partially verified |
| Clean-run reproducibility, repo secret review, delivery documentation | `scripts/test-backend.ps1`, this status and root docs | Phase 7 rerun and isolated Compose startup in progress | Pending |

The original assessment brief is preserved at [ASSESSMENT_BRIEF.md](ASSESSMENT_BRIEF.md). Approved business rules are in [Decisions](DECISIONS.md). Earlier design and status sections are historical records; requirements and acceptance criteria remain authoritative.

## Phase 7 verification log

- Frontend: `npm ci`, production `npm run build`, and `npm audit` completed; build succeeded and audit reported zero vulnerabilities. Vite emitted React Router `use client` module-directive warnings.
- Backend integration suite: **36 tests, 36 passed, 0 failures, 0 errors, 0 skipped** against an isolated PostgreSQL database, Redis 7.4.10, and RabbitMQ 4.2.9. Coverage includes availability derivation, reservation ownership/recovery, expiry boundaries, concurrency, Redis fallback/invalidation, broker outage/retry/DLQ, Phase 1 text trimming and `startsAt` update rules (`96c9e76`), and Phase 2 authoritative `GET /api/v1/admin/events` (`REPEATABLE_READ`, `Cache-Control: no-store`).
- Frontend checkpoint: `ffb40c6` applies Phase B/C redesign. Phase 2 switches `/admin/events` to `GET /api/v1/admin/events` with inventory summary and adds inline `fieldErrors` linked via `aria-describedby` in `AdminEvents.jsx`.
- `docker compose up -d --build --wait` passed on the root project; all six services reported healthy. Frontend HTTP, public event API availability shape, and the OpenAPI `/api/v1/me/reservations` route passed a local smoke check. This was not a fresh uniquely named Compose project or authenticated browser walkthrough.
- Frontend `npm.cmd run build` passed. Vite emitted the existing React Router `use client` module-directive warnings.
- The backend test script retains its isolated PostgreSQL databases and roles for inspection and removed its dedicated Redis/RabbitMQ test containers.
- This task adds owner-requested availability and reservation-recovery behavior without changing the preserved assessment brief or adding schema migrations/dependencies.
- No functional scope change is planned. See [Testing](TESTING.md) for repeatable commands and known failure semantics and [DEMO](DEMO.md) for the reviewer walkthrough.

## Known limits and remaining evidence

- The payment action simulates confirmation; it does not charge a payment method. Notification delivery is represented by a consumer log.
- Event lifecycle fields such as unpublished, cancelled, or closed are not implemented in the current `Event` model; this change preserves the existing event-start cutoff and does not add lifecycle states.
- The deployment decision is one backend instance. Public Redis reads can be briefly stale until invalidation or the 30-second TTL. RabbitMQ delivery is at least once; the durable processed-message row prevents duplicate processing, while a crash between that commit and the simulated log can omit the log line.
- Confirm a fresh Compose project can build/start independently, completes every health check, imports the realm, serves the frontend/API/Swagger, and can complete one real PKCE user booking before claiming clean-start acceptance.
- Verify automated test containers are removed after both successful and failed Maven invocations. Test databases and roles are deliberately retained for inspection.
- Review repository-tracked files for credentials and record `git diff --check` and final working-tree status. Do not commit or push without owner approval.
