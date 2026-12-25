# Technical Constraints

## Assessment requirements and selected stack

| Area | Assessment requirement | Tixora selection |
|---|---|---|
| Backend | Java, Golang, or Ruby; any framework | Java 21, Spring Boot, Maven |
| Frontend | React, Vue, or Angular | React and Vite |
| Database | PostgreSQL or MySQL | PostgreSQL |
| Authentication | Keycloak, OIDC, JWT; Authorization Code Flow with PKCE | Keycloak with a realm export and automatic import |
| Cache | Redis | Redis for public event reads |
| Messaging | Kafka or RabbitMQ | RabbitMQ |
| API | RESTful with OpenAPI/Swagger | RESTful API documented with OpenAPI/Swagger |
| Deployment and version control | Docker, Docker Compose, Git | Dockerized local stack with Compose and Git |

## Approved implementation constraints

- Use one Spring Boot monolith with a Controller, Service, and Repository architecture and Package by Layer.
- Manage the schema with Flyway and set Hibernate `ddl-auto: validate`.
- Keep inventory authority in PostgreSQL. Redis caches event representations.
- Map absolute timestamps to PostgreSQL `timestamptz` and Java `Instant`. Exchange ISO 8601 UTC timestamps and use Asia/Ho_Chi_Minh explicitly at the input and display boundaries. Apply the same semantics locally and in Docker, regardless of JVM, OS, browser, or database session defaults.
- Check expiry in the transaction after acquiring the appropriate lock. Select the locking and expiry processing mechanisms during System Design.
- Keep payment simulated and notification delivery limited to consumer logs. Email, SMS, external notification providers, real payment gateways, refunds, extra roles, microservices, and Kubernetes are outside the approved scope.

See [Business Rules](04-business-rules.md) for observable behavior and [Decisions](../DECISIONS.md) for rationale.
