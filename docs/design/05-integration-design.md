# Integration Design

**Status: Approved and complete.** Runtime verification is tracked in [Project Status](../PROJECT_STATUS.md). API behavior is defined in [API Design](04-api-design.md).

## Keycloak

- Realm `tixora` enables self-registration with USER as the default application role. ADMIN is independent. Seed `tixora-admin`, `tixora-user-one`, and `tixora-user-two`. The optional management purpose is served by the separate local bootstrap account `keycloak-local-admin`, not by the application admin.
- Public OIDC client `tixora-web` requires Authorization Code Flow with PKCE S256. Disable implicit flow, password grants, and service accounts. Restrict callback to `/auth/callback`, logout return to `/`, and web origin to the configured browser frontend origin. The SPA uses Keycloak directly, keeps tokens in memory, and clears its session on logout.
- Map `tixora-api` into the access token audience. Spring Security validates the signature, exact issuer, audience, and expiration, maps the two application roles, and derives ownership from `sub`. Allow API CORS only for the configured frontend origin, methods and headers, and expose `Location` and `X-Server-Time`.
- The browser-facing issuer defaults to `http://localhost:8081/realms/tixora`. A containerized backend fetches JWKS from `http://keycloak:8080/realms/tixora/protocol/openid-connect/certs`. A host backend uses the host URL for JWKS. A changed host port must also change the public issuer and SPA settings. Import the mounted realm at startup. Startup import skips existing realms.

## PostgreSQL and Redis

- Use one PostgreSQL 17 instance. `tixora_app` and `keycloak` have separate non-superuser owner logins and distinct credentials. Revoke PUBLIC access on both databases and their public schemas and unnecessary PUBLIC connect and temporary privileges on the maintenance databases. Flyway manages the application schema and Hibernate validates it. Keycloak manages its own schema.
- Cache public event responses as explicit JSON DTOs. Use cache names `eventList` and `eventDetail`, with keys `tixora:v2:eventList::{encodedNormalizedQuery}:{page}:{size}` and `tixora:v2:eventDetail::{eventId}`. Store string prices, UTC timestamps, and derived ticket availability. Bump the cache key version when the cached response shape changes.
- Use a fixed TTL of at most 30 seconds. After a successful commit that changes displayed data, evict affected detail and list variants. Expiry processing also evicts after commit. Payment invalidates any caches showing sold or held counts. A process-local generation counter advances before eviction. A cache miss skips its write if a commit intervened during loading and removes the key if a commit overlapped the write. This assumes one backend instance. A failed eviction can briefly expose old public counts. Fall back to PostgreSQL if Redis is unavailable. Admin and booking decisions always query PostgreSQL.

## RabbitMQ

| Purpose | Approved design |
|---|---|
| Booking route | Durable direct exchange `tixora.booking`, routing key `booking.confirmed`, durable queue `tixora.booking.notifications`. |
| Dead-letter route | Durable direct exchange `tixora.booking.dlx`, routing key `booking.notification.failed`, durable queue `tixora.booking.notifications.dlq`. |
| Relay | Publish persistent messages with their stable outbox message IDs. Require publisher confirms and mandatory routing. Retry pending rows on later polls when publication fails. |
| Consumer | Commit deduplication before attempting the notification log and acknowledging. Use bounded backoff for transient failures, initially three attempts total with 1s and 2s delays. Reject malformed or exhausted deliveries without immediate requeue. Replay DLQ messages deliberately with the original ID. |
| Recovery | Broker failure does not roll back a booking. An outbox record retains publication intent, and a durable processing record is authoritative if a crash omits the simulated notification log. |

Phase 1 provides the broker and its local virtual host. Application topology declaration, relay, consumer, Redis caching, and backend JWT enforcement remain application integration work.
