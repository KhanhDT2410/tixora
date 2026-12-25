# Tixora reviewer demo

Use the local stack from the repository root. Before starting, copy `.env.example` to `.env` and set distinct local passwords for the database, Keycloak, RabbitMQ, and the three realm users. Usernames are `tixora-admin`, `tixora-user-one`, and `tixora-user-two`. Their passwords are only the values you set in `.env`; the repository has no shared demo password. Keep the browser on `localhost` so it matches the configured OIDC issuer and SPA client.

Start and check the services:

```powershell
docker compose config --quiet
docker compose up -d --build --wait
docker compose ps
```

Open `http://localhost:5173` (API: `http://localhost:8080/api/v1`; Swagger: `http://localhost:8080/swagger-ui.html`). The following sequence takes about 5–10 minutes if the images are already built.

## Walkthrough

1. **Guest discovery:** Browse and search events, open details, and try a protected booking action. The public list and detail include remaining inventory; protected actions direct the guest to sign in.
2. **Admin event setup:** Sign in as `tixora-admin`. Create a future event with a name, location, whole-VND price, and capacity (for example, 10). Check the displayed sold, held, and remaining counts. Edit the event, then attempt a capacity below sold plus held and confirm the API rejects the update.
3. **User reservation and recovery:** In a separate browser profile, sign in as `tixora-user-one`, open the event, and reserve two tickets. Open My Reservations, verify the event, reservation ID, quantity, status, timestamps, and five-minute countdown. Reload the page and continue payment before expiry; the countdown resumes from server time. Cross the four-ticket per-user limit with another request and inspect the clear error.
4. **Simulated payment and ticket:** Confirm payment before expiry. Open My Reservations and use View Tickets, then show the two issued tickets. Repeating confirmation returns the same result rather than issuing more tickets.
5. **Ownership check:** Sign in as `tixora-user-two` in another profile and attempt to access the first user's reservation URL or list. The server returns no other user's reservation. A client-supplied owner ID is not used as identity.

## Integration evidence

After the booking, inspect recent outbox and consumer rows (substitute the reservation UUID; do not include credentials):

```powershell
docker compose exec -T postgres psql -X -U postgres -d tixora_app -c "SELECT o.message_id, o.published_at, p.processed_at FROM booking_outbox o LEFT JOIN processed_messages p USING (message_id) WHERE o.reservation_id = '<reservation-uuid>';"
docker compose exec -T rabbitmq rabbitmqctl list_queues -p tixora name messages consumers
docker compose logs --since 10m backend | Select-String 'Simulated booking notification processed'
docker compose exec -T redis redis-cli --scan --pattern 'tixora:v2:eventList::*'
```

The outbox row records publication, the processing row proves durable message de-duplication, and the backend log shows the simulated notification. Public event data uses a Redis TTL of at most 30 seconds. A RabbitMQ delivery is at least once; the processing row, not a log line, is the durable evidence.

## Additional checks

- Cancel a second active hold and retry cancellation; it remains cancelled and stock is released once.
- Let another hold expire. The checkout shows its terminal state and no payment action; the inventory becomes available.
- Try an ADMIN-only page as a USER and a USER-only booking action as an ADMIN; role checks remain explicit.
- Full automated test instructions and coverage are in [TESTING.md](TESTING.md). Current pass/fail evidence is in [PROJECT_STATUS.md](PROJECT_STATUS.md).

Stop the standard stack while preserving local data with `docker compose stop`. Do not use `down -v` if you want to retain the database and realm state.
