# Tixora - Project Overview

## Purpose

This document introduces Tixora and summarizes its goals, users, and scope. The original requirements are preserved in the [assessment brief](../ASSESSMENT_BRIEF.md). The [functional requirements](03-functional-requirements.md) and [business rules](04-business-rules.md) incorporate the approved clarifications.

## Project Background

Tixora is an event ticket booking platform being developed as a Junior Backend Developer assessment project. The inspected repository currently contains a Spring Boot backend scaffold. A React/Vite frontend and the booking features described here have not yet been implemented.

## Problem Statement

Event ticket booking requires more than displaying events and accepting requests. The platform must coordinate limited ticket inventory when users reserve tickets concurrently, enforce reservation time limits and per-user limits, and ensure that payment and ticket issuance remain consistent. Tixora is intended to provide these capabilities through a clearly defined backend API and a browser-based user experience.

## Objectives

- Provide event discovery and administration for the defined user roles.
- Support time-limited ticket reservations and simulated payment.
- Preserve inventory and booking consistency, including under concurrent requests.
- Protect users' bookings and tickets from access by other users.
- Demonstrate the specified backend, frontend, authentication, data, cache, messaging, and local infrastructure technologies.

## Target Users and Roles

| Role | Confirmed capabilities |
|---|---|
| **ADMIN** | Create and update events; view ticket inventory and booking statistics. |
| **USER** | Reserve tickets, simulate payment, cancel reservations, and view purchased tickets. |

Event lists and details are public and show remaining ticket quantities. Keycloak handles registration, sign-in, and sign-out. Self-registration assigns USER, and ADMIN privileges are managed through Keycloak. ADMIN does not implicitly inherit USER permissions. The backend enforces role permissions and resource ownership using the authenticated identity.

## Scope Overview

The project covers event management and discovery, reservation and payment simulation, ticket access, and the supporting infrastructure named in the technology direction. Reservations hold inventory for five minutes and expire when server time is at or past the expiry timestamp. The four-ticket limit counts purchased tickets and tickets in active, unexpired holds for the same user and event. The system releases inventory for expired or cancelled reservations, prevents overselling, and rejects first-time payment of expired or cancelled reservations. Payment checks expiry inside the transaction after acquiring the appropriate lock. Repeating a successful confirmation returns the previous result without issuing additional tickets.

PostgreSQL is authoritative for ticket inventory. Redis caches event lists and details and invalidates affected entries when displayed event or inventory data changes. RabbitMQ delivers successful booking events to a consumer that simulates notifications by logging them and handles duplicate deliveries without processing them again. The frontend restores the server-time-based reservation countdown after a page reload.

## High-Level System Capabilities

- Admin event creation and updates for name, description, scheduled time, location, ticket price, and total ticket capacity, with sold, held, and remaining ticket counts.
- Public event browsing with pagination, search by name, and event details.
- User reservation, reservation cancellation, simulated payment, and purchased-ticket viewing.
- Five-minute holds, a maximum of four tickets per user per event including active reservations, and inventory release on expiration or cancellation.
- Concurrent booking protection and an admin capacity rule: total capacity cannot be reduced below sold plus reserved tickets.
- Input validation and authorization that prevents access to another user's reservations and tickets. The backend does not accept a client-supplied user ID as the acting identity.
- Idempotent payment confirmation and duplicate-safe notification processing.
- Event list, event detail, payment with countdown, My Tickets, and event administration screens. The frontend shows clear errors for sold-out events, ticket-limit violations, and expired reservations, and prevents repeated submissions while a request is pending.

## Technology Overview

| Area | Technology direction |
|---|---|
| Backend | Java 21, Spring Boot, Maven |
| Frontend | React, Vite |
| Database | PostgreSQL, Flyway schema migrations, Hibernate schema validation |
| Architecture | Spring Boot monolith with Package by Layer |
| Time handling | UTC instants; Asia/Ho_Chi_Minh for business input and display |
| Authentication | Keycloak OIDC and JWT |
| Cache | Redis |
| Messaging | RabbitMQ |
| API | RESTful API with OpenAPI/Swagger |
| Local infrastructure | Docker and Docker Compose |
| Version control | Git |

These are project technology choices, not evidence that each integration is already implemented. The current repository has a backend Maven project; the frontend and the requested infrastructure beyond the existing PostgreSQL Compose setup are not present.

## Scope boundaries

Payment is simulated, and notification delivery is represented by a consumer log. See [Scope and Priorities](02-scope-and-priorities.md) for delivery boundaries, [Technical Constraints](06-technical-constraints.md) for stack requirements, and [Decisions](../DECISIONS.md) for approved choices and rationale.
