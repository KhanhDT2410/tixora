# Tixora - Scope and Priorities

## Purpose

This document groups delivery scope from the [assessment brief](../ASSESSMENT_BRIEF.md) and the approved clarifications. Detailed behavior is tracked in the [functional requirements](03-functional-requirements.md) and [business rules](04-business-rules.md).

## Must-Have Features

### Roles, authentication, and authorization

- Support the ADMIN and USER roles. Self-registration assigns USER, and ADMIN privileges are managed through Keycloak.
- Use Keycloak for registration, sign-in, and sign-out. Use Authorization Code Flow with PKCE for the frontend. Send bearer access tokens to protected APIs and refresh expired access tokens automatically.
- Validate token signature, issuer, audience, and expiration on the backend. Return `401` for missing or invalid tokens on protected endpoints and `403` for insufficient role permissions.
- Derive the acting user from the token. Do not accept a client-supplied user ID as the acting identity or store user passwords in the backend.
- Restrict reservation and ticket access and actions to the resource owner. Enforce ADMIN and USER permissions explicitly. ADMIN does not implicitly inherit USER permissions.
- Supply a realm export with one admin and two test users and import it automatically when starting Docker Compose.

### Events

- Allow an ADMIN to create and update event name, description, scheduled time, location, ticket price, and total ticket capacity.
- Provide public event lists and details, both with remaining ticket quantities. The list supports pagination, case-insensitive partial search by name, and deterministic ordering.
- Allow an ADMIN to view sold, held, and remaining ticket counts.
- Prevent an ADMIN from reducing event capacity below the number of sold tickets plus tickets in active, unexpired holds.
- Validate inputs for event management, discovery, and booking operations.

### Reservations, inventory, and payment simulation

- A reservation holds tickets for five minutes and expires when server time is at or past `expiresAt`.
- Enforce a maximum of four tickets per user per event, counting purchased tickets plus tickets in active, unexpired holds.
- Release held inventory when a reservation expires or is cancelled.
- Prevent ticket overselling when booking requests occur concurrently.
- Allow a user to cancel an active PENDING reservation or simulate payment. Repeated cancellation returns prior success for CANCELLED. Cancellation of CONFIRMED or EXPIRED returns HTTP 409.
- Reject first-time payment for expired or cancelled reservations. Check expiry inside the payment transaction after acquiring the appropriate lock.
- Return the previous successful result for repeated payment confirmation without issuing additional tickets.
- Allow users to view their purchased tickets.

### Cache, notifications, and frontend behavior

- Store authoritative inventory in PostgreSQL. Cache event lists and details in Redis and invalidate affected entries when displayed event or inventory data changes.
- Publish a RabbitMQ event after successful booking. The consumer simulates notification delivery by logging and skips duplicate deliveries.
- Provide event list, event detail, payment with countdown, My Tickets, and event administration screens.
- Show clear errors for sold-out events, ticket-limit violations, and expired reservations. Disable repeated submissions while a request is pending.
- Use Vietnam time for business input and display. Restore the countdown correctly after reloading the payment page using server time and the expiration timestamp. Visual appearance is outside assessment grading.

### Project technology direction

- Use Java 21, Spring Boot, and Maven for the backend; React and Vite for the frontend.
- Use PostgreSQL, Keycloak OIDC/JWT, Redis, RabbitMQ, Docker, Docker Compose, and Git.
- Deliver a Spring Boot monolith organized by layer. Manage the database schema with Flyway, use Hibernate `ddl-auto: validate`, and store timestamps in UTC.
- Provide REST APIs with OpenAPI/Swagger documentation.

## Should-Have Features

No separate Should-have product features were identified in the supplied requirements. The Must-have features above remain in scope; this category is not a way to defer or silently remove them.

## Could-Have Features

No Could-have features were specified. Optional enhancements should be added only after the project owner approves them.

## Explicitly Excluded from the Current Scope

- Processing real payments or integrating a payment provider; the stated requirement is payment simulation.
- Additional user roles or product domains beyond the named ADMIN and USER capabilities.
- Kubernetes or a microservices architecture; neither is part of the stated technology direction.

Refunds for completed purchases, external notification delivery, and other unspecified extensions require approval before entering scope.

## MVP completion

Verify the scenarios in [Acceptance Criteria](07-acceptance-criteria.md) and the constraints in [Non-Functional Requirements](05-non-functional-requirements.md) and [Technical Constraints](06-technical-constraints.md). The one-second countdown tolerance under normal network conditions is an approved design target. The brief requires server-based countdown accuracy after reload.

See [Project Status](../PROJECT_STATUS.md) for remaining design work and [Decisions](../DECISIONS.md) for approved choices.
