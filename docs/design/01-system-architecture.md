# System Architecture

**Status: Approved.** See [Decisions](../DECISIONS.md) and [Technical Constraints](../requirements/06-technical-constraints.md).

## Runtime and responsibilities

```mermaid
flowchart LR
    Visitor --> SPA["React/Vite SPA"]
    USER --> SPA
    ADMIN --> SPA
    SPA -->|"OIDC / PKCE"| KC["Keycloak"]
    SPA -->|"REST / bearer access token"| API["Spring Boot monolith"]
    API -->|"Signing keys"| KC
    API -->|"Queries and transactions"| DB["PostgreSQL"]
    API -->|"Public event response cache"| Redis
    API -->|"Outbox relay publishes"| MQ["RabbitMQ"]
    MQ -->|"Notification consumer receives"| API
    API -->|"Simulated notification"| Log["Application log"]
```

React provides event discovery, payment with a server-based countdown, My Tickets, and event administration. Spring Boot serves REST and OpenAPI, enforces business rules, and hosts the expiry scheduler, outbox relay, and notification consumer. PostgreSQL owns inventory and booking data. Flyway manages the schema and Hibernate validates it. Keycloak manages credentials, roles, and tokens. Redis caches public reads. RabbitMQ transports booking notifications. Docker Compose runs the stack and imports the realm with one demo admin and two demo users.

## Package by Layer

| Package under `com.tixora.backend` | Responsibility |
|---|---|
| `controller` | HTTP requests, request validation, and responses |
| `service` | Business rules, use cases, and transaction boundaries |
| `repository` | Database access, including inventory queries, locks, and outbox records |
| `entity`, `enums` | JPA entities and enumerated values |
| `dto.request`, `dto.response` | API request and response contracts |
| `config`, `security`, `exception` | Framework and integration configuration, authentication and authorization, and error handling |
| `scheduler`, `messaging` | Scheduled jobs and RabbitMQ publishers and consumers |

```mermaid
flowchart LR
    HTTP["Controllers and DTOs"] --> S["Services"]
    JOBS["Schedulers and message handlers"] --> S
    S --> R["Repositories"]
    R --> DB["PostgreSQL"]
    S --> C["Public read cache"]
    S -.->|"After-commit invalidation"| C
```

Use a single Spring Boot application with Controller, Service, and Repository layers. Keep event, booking, and notification responsibilities in named classes within these packages. Controllers map DTOs and delegate to services. Services own transactions and obtain event locks and inventory totals from repositories. Scheduled jobs and message handlers delegate business operations to services. Create packages as needed, and add an interface or base class only when it serves a concrete need.

## Authentication, errors, and configuration

- The SPA uses Keycloak Authorization Code Flow with PKCE for sign-in, handles registration, refresh and sign-out, and sends bearer access tokens to protected APIs. Spring Security validates signature, issuer, audience and expiry. Map ADMIN and USER independently and derive ownership from the validated token subject in the configured issuer. Public event discovery requires no token.
- Return 401 for missing or invalid credentials, 403 for insufficient roles, and 409 for cancellation of a confirmed or expired reservation. Document remaining error mappings during API design. Use stable error codes and readable messages, with field details where relevant.
- Externalize service endpoints, issuer, audience, browser origins, and credentials. Keep real secrets out of configuration examples and logs. Limit seeded credentials to the local assessment realm. Use explicit `Asia/Ho_Chi_Minh` conversion at input and display boundaries.

## Failure and cache behavior

- **Redis:** Cache public event list variants and details for at most 30 seconds. After a successful commit, invalidate the affected detail and list entries when displayed data changes, including after expiry processing. Fall back to PostgreSQL when Redis is unavailable. A concurrent refill, missed invalidation, or a commit followed by a delayed invalidation can leave a short-lived stale snapshot. Business decisions always use PostgreSQL.
- **RabbitMQ:** Confirmations can commit while the broker is unavailable. The outbox relay retries using the same message ID. The durable consumer processing record is authoritative. A crash after that commit and before the simulated log may omit a log line.
- **Keycloak:** Public discovery remains available. Sign-in, registration, and refresh depend on Keycloak. Protected operations can continue for unexpired tokens whose signatures the API can verify with available keys. Deny protected operations when verification cannot complete.

**Traceability:** FR-01–04 and BR-08–10 / AC-01–06; FR-11–13 and BR-10–14 / AC-13–18.
