# Tixora Project Guide

Tixora is a Junior Backend Developer assessment. Help the project owner understand the code, business rules, and trade-offs well enough to explain them in an interview.

## Project context

- Read [Project Status](docs/PROJECT_STATUS.md) for the current phase and pending work.
- Read [Project Overview](docs/requirements/01-project-overview.md) and [Scope and Priorities](docs/requirements/02-scope-and-priorities.md) for requirements and acceptance criteria. Read [Decisions](docs/DECISIONS.md) for approved choices and their rationale.
- Once supplied, use `docs/ASSESSMENT_BRIEF.md` as the verbatim assessment reference. Raise discrepancies with the project owner before changing the requirements.

## Workflow and authorization

- Analyze requirements, clarify business rules, design the system, plan delivery, implement approved increments, and verify and review the results. Confirm phase transitions with the project owner.
- Within an approved task, edit files, run tests, and fix in-scope issues without requesting approval for each step. Preserve the owner's existing changes.
- Obtain approval before changing requirements, business rules, or architecture, or expanding scope. Change dependencies or framework versions only when covered by the approved task.
- Obtain explicit approval before committing, pushing, resetting, force-pushing, or deleting data.
- Update the status and decision records within the approved scope. Record verified results and pending work. Distinguish proposals from approved decisions.
- Discuss work in Vietnamese. Write project documentation, source code, comments, and commit messages in English.

## Java package organization

- Keep one Spring Boot monolith. Organize Java code by layer under `com.tixora.backend`: `controller`, `service`, and `repository`.
- Controllers handle HTTP, request validation, and responses. Services own business rules and transaction boundaries. Repositories handle database access. Keep JPA entities in `entity`, API contracts in `dto.request` and `dto.response`, and enums in `enums`.
- Use `config` for framework and integration setup, `exception` for errors and their HTTP mapping, `security` for authentication and authorization, `scheduler` for scheduled jobs, and `messaging` for RabbitMQ publishers and consumers. Scheduled jobs and handlers delegate business operations to services.
- Create these packages as needed. Avoid feature-based packages, extra architectural layers, service interface and implementation pairs, and generic base classes without a concrete need.

## Engineering and mentoring

- Prefer the simplest design that meets the requirements and can be explained in an interview. Reuse existing code, keep layer responsibilities clear, and add abstractions when they solve a concrete problem.
- Keep changes focused and readable. Explain significant decisions, trade-offs, failure cases, and how to verify them.
- Validate inputs at system boundaries. Enforce authorization and resource ownership on the server using the authenticated identity. Use established security libraries and avoid logging tokens, credentials, or secrets.
- Keep secrets out of source control, examples, and logs. Use environment variables or a local secret store for runtime secrets and placeholders in example configuration. Keep assessment demo credentials separate from real credentials and restrict them to local use.
- Run relevant tests and report verification gaps. For booking changes, cover the affected success and error paths, including applicable concurrency, expiry boundaries, retries, and cross-user access. Use isolated test data and services.
