# REST API Design

**Status: Approved and complete.** All paths below use the `/api/v1` prefix. See [Business Rules](../requirements/04-business-rules.md), [Acceptance Criteria](../requirements/07-acceptance-criteria.md), and [Concurrency and Transaction Design](03-concurrency-and-transaction-design.md).

## Conventions

- Use JSON with camelCase fields. Event IDs are positive decimal strings within the PostgreSQL bigint range. Reservation and ticket IDs are UUID strings. Counts and quantities are JSON integers.
- Monetary fields are exact VND decimal strings. A unit price matches `[1-9][0-9]{0,18}`. Reject fractional strings, JSON numbers, scientific notation, and out-of-range prices. Totals can need up to 20 digits. Keep them as strings or exact integers in the browser.
- Public event list and detail responses include a fresh `X-Server-Time` UTC instant after reading the cache or database. The SPA uses elapsed monotonic time from receipt to estimate the event cutoff. Booking checks server time after locking.
- Reject NUL in event text and search queries with a field-specific 400. History pages whose offset exceeds the JPA integer range return an empty slice.
- Serialize timestamps in ISO 8601 UTC with a `Z` suffix and up to microsecond precision. The UI interprets admin input and displays dates in Asia/Ho_Chi_Minh. Reservation creation and detail include fresh `serverTime` and `expiresAt`; return effective EXPIRED for overdue PENDING holds.
- Event listing uses zero-based `page` (default 0) and `size` (default 10, range 1–100), with `{items, page, size, hasNext}`. Sort by `startsAt ASC, id ASC` using numeric event IDs. Pages beyond the results are empty.
- Use Keycloak directly for registration, login, logout, and refresh. OpenAPI declares `bearerAuth` as HTTP bearer with JWT format. Protected operations document their required role. Public operations declare `security: []`. ADMIN and USER permissions are independent. Take ownership only from the validated token subject.
- Reject malformed input and unknown request fields with `400 VALIDATION_FAILED`. Protected operations return `401 AUTHENTICATION_REQUIRED` or `401 INVALID_ACCESS_TOKEN` with a Bearer challenge and `403 FORBIDDEN` for missing role permissions. Missing and other-owned reservations both return `404 RESERVATION_NOT_FOUND`.
- Error shape is `{code, message, retryable, fieldErrors}`; a field error is `{field, message}`. Use an empty array when no field is involved. Return `500 INTERNAL_ERROR` for unexpected failures without exposing internals. For a rolled-back lock timeout or deadlock, return `503 BOOKING_CONTENTION` with `retryable: true`. State conflicts are 409. Do not automatically retry hold creation after an ambiguous response.

## Public and admin event endpoints

Endpoints have no body or query parameters unless specified. Protected endpoints also use the common authentication errors.

| Method and path | Access and purpose | Input | Success and endpoint errors | Acceptance |
|---|---|---|---|---|
| GET `/events` | Public browse and search | Optional `q`, `page`, `size`. Trim `q`, cap at 200 characters, treat blank as absent, and match a literal case-insensitive substring. Apply the common pagination. | 200 EventPage. 400 VALIDATION_FAILED. | AC-06/13/22 |
| GET `/events/{eventId}` | Public event detail | Valid event ID | 200 EventDetail. 400 VALIDATION_FAILED, 404 EVENT_NOT_FOUND. | AC-06/13/15/22 |
| GET `/admin/events/{eventId}` | ADMIN. Load authoritative event and inventory for editing. | Valid event ID | 200 AdminEvent from PostgreSQL, with `Cache-Control: no-store`. 400 VALIDATION_FAILED, 404 EVENT_NOT_FOUND. | AC-02/04 |
| POST `/admin/events` | ADMIN. Create an event. | EventWrite. Start time must be in the future. | 201 AdminEvent with `Location: /api/v1/admin/events/{eventId}`. 400 VALIDATION_FAILED. Each successful submission creates an event. | AC-02/04/05/15/21 |
| PUT `/admin/events/{eventId}?version={version}` | ADMIN. Replace all editable fields. | Full EventWrite and the nonnegative `version` from the last admin read or save. Check the version and capacity under lock. A changed start time must be in the future and the event must not have started. | 200 AdminEvent with the resulting version. 400 VALIDATION_FAILED, 404 EVENT_NOT_FOUND, 409 EVENT_VERSION_CONFLICT or CAPACITY_BELOW_ALLOCATED, 503 BOOKING_CONTENTION. Reload stale data and review changes before resubmitting. | AC-02/04/05/13/20/21 |
| GET `/admin/events/{eventId}/inventory` | ADMIN. Monitor authoritative counts. | Valid event ID | 200 Inventory from PostgreSQL with `Cache-Control: no-store`. 400 VALIDATION_FAILED, 404 EVENT_NOT_FOUND. | AC-02/04/07–12 |

| Schema | Fields |
|---|---|
| EventWrite | Required `name`, `description`, `location`, `startsAt`, `ticketPriceVnd`, `totalCapacity`. Text fields are nonblank with maxima 200, 2000, and 255 respectively. Capacity is an integer from 1 to 2147483647. |
| EventSummary | `id, name, location, startsAt, ticketPriceVnd, remainingQuantity, availabilityStatus` |
| EventDetail | EventSummary plus `description` |
| EventPage | `items: EventSummary[], page, size, hasNext` |
| AdminEvent | EventDetail plus `version, totalCapacity, soldQuantity, heldQuantity` |
| Inventory | `eventId, totalCapacity, soldQuantity, heldQuantity, remainingQuantity` |

`availabilityStatus` is derived from the same authoritative inventory calculation: AVAILABLE when remaining quantity is positive; TEMPORARILY_UNAVAILABLE when remaining is zero and at least one unexpired PENDING hold exists; otherwise SOLD_OUT. Expired, cancelled, and other non-active reservations are not holds. This is display state, not an additional database column. Public reads use the approved Redis cache. Admin detail and inventory bypass Redis and return current PostgreSQL data. The admin screen can use the public list to find an event, then load the admin detail before editing.

## Reservation, payment, and ticket endpoints

All endpoints require USER. Reservation paths validate the UUID and verify ownership. Reservation and ticket responses use `Cache-Control: no-store`.

| Method and path | Purpose and input | Success and idempotency | Endpoint errors | Acceptance |
|---|---|---|---|---|
| POST `/reservations` | Hold tickets using `{eventId, quantity}`. Quantity is 1–4. Check event start, stock, and user allocation under lock in that order. | 201 Reservation and `Location: /api/v1/reservations/{reservationId}`. Each successful submission creates a hold. | 400 VALIDATION_FAILED, 404 EVENT_NOT_FOUND, 409 EVENT_STARTED / INSUFFICIENT_INVENTORY / TICKET_LIMIT_EXCEEDED, 503 BOOKING_CONTENTION. | AC-03/05/07–09/17/19 |
| GET `/reservations/{reservationId}` | View an owned reservation and restore countdown after reload. | 200 Reservation, including terminal states. No side effects. Use `expiresAt - serverTime` with a monotonic client timer and refetch at expiry. | 400 VALIDATION_FAILED, 404 RESERVATION_NOT_FOUND. | AC-03/09/16/19 |
| POST `/reservations/{reservationId}/cancel` | Cancel an owned active hold. No body. | 200 Cancellation. Replay the original successful response for CANCELLED without releasing inventory again. | 400 VALIDATION_FAILED, 404 RESERVATION_NOT_FOUND, 409 RESERVATION_CONFIRMED / RESERVATION_EXPIRED, 503 BOOKING_CONTENTION. | AC-03/10/12 |
| POST `/reservations/{reservationId}/confirm-payment` | Simulate payment for an owned reservation. No body or client-supplied amount. | 200 PaymentConfirmation on success and replay, even after the original hold deadline. | 400 VALIDATION_FAILED, 404 RESERVATION_NOT_FOUND, 409 RESERVATION_CANCELLED / RESERVATION_EXPIRED, 503 BOOKING_CONTENTION. | AC-03/09/11/12/19–21 |
| GET `/me/reservations` | List the caller's reservations. No pagination or caller-supplied owner ID. | 200 `{items: MyReservation[]}` ordered by creation time descending. Return all lifecycle states; report overdue PENDING records as effective EXPIRED without requiring scheduler mutation. Include event name and fresh `serverTime`; use `Cache-Control: no-store`. | Common authentication and authorization errors. | User-requested recovery extension |
| GET `/me/tickets` | List the caller's tickets. No pagination or caller-supplied ID. | 200 `{items: PurchasedTicket[]}`, ordered by confirmation descending then ticket ID ascending. Empty list when no tickets exist. | Common authentication and authorization errors. | AC-03/11/17/20 |

| Schema | Fields |
|---|---|
| Reservation | `id, eventId, status, quantity, unitPriceVnd, totalPriceVnd, createdAt, expiresAt, serverTime, confirmedAt, cancelledAt`. Status is PENDING, CONFIRMED, CANCELLED, or EXPIRED. Action timestamps are nullable. |
| MyReservation | `id, eventId, eventName, status, quantity, unitPriceVnd, totalPriceVnd, createdAt, expiresAt, serverTime, confirmedAt, cancelledAt`. Ownership is derived from the validated JWT subject. |
| Cancellation | `reservationId, status: "CANCELLED", cancelledAt` |
| PaymentConfirmation | `reservationId, eventId, status: "CONFIRMED", quantity, unitPriceVnd, totalPriceVnd, confirmedAt, ticketIds` in issuance order, from immutable confirmation data. |
| PurchasedTicket | `ticketId, reservationId, confirmedAt, unitPriceVnd, event: {id, name, startsAt, location}`. Event details are current. |

A received `503 BOOKING_CONTENTION` indicates rollback and may be retried with bounded backoff. A lost response has an unknown outcome. Payment and cancellation can be retried by reservation ID. For hold creation after a lost response, neither the browser nor an HTTP retry layer should automatically submit another hold.

## Examples

`POST /admin/events` request:

```json
{"name":"Saigon Jazz Night","description":"An evening of live jazz.","location":"Ho Chi Minh City","startsAt":"2027-03-20T12:00:00Z","ticketPriceVnd":"350000","totalCapacity":200}
```

`GET /admin/events/42` response:

```json
{"id":"42","name":"Saigon Jazz Night","description":"An evening of live jazz.","location":"Ho Chi Minh City","startsAt":"2027-03-20T12:00:00Z","ticketPriceVnd":"350000","totalCapacity":200,"soldQuantity":184,"heldQuantity":4,"remainingQuantity":12}
```

`POST /reservations` request and response:

```json
{"eventId":"42","quantity":2}
```

```json
{"id":"d1304e20-164e-44e6-ab97-56d2cda78dc6","eventId":"42","status":"PENDING","quantity":2,"unitPriceVnd":"350000","totalPriceVnd":"700000","createdAt":"2027-03-20T11:55:00Z","expiresAt":"2027-03-20T12:00:00Z","serverTime":"2027-03-20T11:55:00.031Z","confirmedAt":null,"cancelledAt":null}
```

`POST /reservations/d1304e20-164e-44e6-ab97-56d2cda78dc6/confirm-payment` response:

```json
{"reservationId":"d1304e20-164e-44e6-ab97-56d2cda78dc6","eventId":"42","status":"CONFIRMED","quantity":2,"unitPriceVnd":"350000","totalPriceVnd":"700000","confirmedAt":"2027-03-20T11:57:12Z","ticketIds":["2b963eed-88a1-44e6-ab97-56d2cda78dc6","458d236e-164e-44e6-ab97-56d2cda78dc6"]}
```

`409` response:

```json
{"code":"INSUFFICIENT_INVENTORY","message":"There are not enough tickets remaining for this request.","retryable":false,"fieldErrors":[]}
```
