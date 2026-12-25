# Non-Functional Requirements

| ID | Quality attribute | Requirement |
|---|---|---|
| NFR-01 | Security | Use the approved Keycloak flow and token validation. Enforce roles and ownership on the backend. Validate untrusted input. Keep secrets and tokens out of source control and logs, with local-only seeded demo accounts as required for assessment startup. |
| NFR-02 | Data integrity | Preserve inventory, reservation states, and ticket issuance across failures and retries. Use PostgreSQL as the inventory authority and Flyway to evolve its schema. |
| NFR-03 | Concurrency | Keep stock, per-user limits, and admin capacity constraints valid when conflicting requests run concurrently. Check expiry after obtaining the relevant lock. |
| NFR-04 | Reliability | Support safe replay of successful payment and cancellation. Prevent duplicate ticket issuance, inventory release, and notification processing. Restore the countdown after reload. |
| NFR-05 | Performance | Use pagination for event lists and Redis for event list and detail reads. The assessment supplies no throughput, latency, availability, or capacity targets. |
| NFR-06 | Maintainability | Keep Controller, Service, and Repository responsibilities clear in the Spring Boot monolith and define the REST contract in OpenAPI. Prefer behavior and dependencies that can be explained in an interview. |
| NFR-07 | Usability | Show business errors and pending states clearly and present date and time in Vietnam time. The approved countdown design target is at most one second of deviation under normal network conditions. Visual appearance is outside assessment grading. |
| NFR-08 | Observability and logging | Emit the simulated booking notification as a log. Keep logs suitable for confirming booking notification processing and free of access tokens, credentials, and secrets. |
| NFR-09 | Deployability | Run the assessment stack with Docker Compose, import the seeded Keycloak realm automatically, and preserve time semantics in local and Docker environments. |
| NFR-10 | Testability | Verify state changes, security outcomes, inventory arithmetic, retries, concurrent requests, and expiry boundaries with isolated test data and controllable time where needed. |

See the [acceptance criteria](07-acceptance-criteria.md) for concrete scenarios.
