import { useCallback, useEffect, useState } from 'react'
import { Link, useParams } from 'react-router-dom'
import { cancelReservation, confirmPayment, getEvent, getReservation } from '../api/tixora'
import { ErrorMessage, Feedback } from '../components/Feedback'
import { useResource } from '../hooks/useResource'
import { useSubmission } from '../hooks/useSubmission'
import { formatDate, formatVnd } from '../utils/format'

const statusLabel = {
  PENDING: 'Awaiting payment', CONFIRMED: 'Confirmed', CANCELLED: 'Cancelled', EXPIRED: 'Expired',
}

export function Checkout() {
  const { reservationId } = useParams()
  return <CheckoutReservation key={reservationId} reservationId={reservationId} />
}

function CheckoutReservation({ reservationId }) {
  const load = useCallback((signal) => getReservation(reservationId, signal), [reservationId])
  const resource = useResource(load)
  const { busy, error, submit } = useSubmission()
  const [terminal, setTerminal] = useState(null)

  function act(action) {
    submit(async () => {
      if (action === cancelReservation && !window.confirm('Cancel this reservation and release its tickets?')) return
      try {
        setTerminal(await action(reservationId))
      } catch (failure) {
        if (failure.status === 409) resource.reload()
        throw failure
      }
    })
  }

  return <>
    <Link className="back" to="/">← Explore events</Link>
    <h1>Checkout</h1>
    <ErrorMessage error={error} />
    <Feedback resource={resource}>{({ reservation, receivedAt, roundTrip }) =>
      <ReservationSummary reservation={reservation} receivedAt={receivedAt} roundTrip={roundTrip}
        terminal={terminal} busy={busy} reload={resource.reload} act={act} />}
    </Feedback>
  </>
}

function ReservationSummary({ reservation, receivedAt, roundTrip, terminal, busy, reload, act }) {
  const loadEvent = useCallback((signal) => getEvent(reservation.eventId, signal), [reservation.eventId])
  const event = useResource(loadEvent)
  const status = terminal?.status ?? reservation.status
  const deadline = receivedAt + Math.max(0,
    Date.parse(reservation.expiresAt) - Date.parse(reservation.serverTime) - roundTrip / 2)
  const [now, setNow] = useState(() => performance.now())
  const seconds = Math.max(0, Math.ceil((deadline - now) / 1000))

  useEffect(() => {
    if (status !== 'PENDING') return
    if (seconds === 0 && !busy) {
      // An early estimate can reach zero just before the server deadline.
      const delay = Math.max(0, roundTrip / 2 - (performance.now() - deadline))
      const timer = setTimeout(reload, delay)
      return () => clearTimeout(timer)
    }
    const timer = setInterval(() => setNow(performance.now()), 100)
    return () => clearInterval(timer)
  }, [status, seconds, busy, reload, roundTrip, deadline])

  return <div className="split">
    <section className="panel">
      <Feedback resource={event}>{(details) => <>
        <h2><Link to={'/events/' + details.id}>{details.name}</Link></h2>
        <p>{details.location} · {formatDate(details.startsAt)}</p>
      </>}</Feedback>
      <dl className="details">
        <div><dt>Reservation ID</dt><dd>{reservation.id}</dd></div>
        <div><dt>Quantity</dt><dd>{reservation.quantity}</dd></div>
        <div><dt>Unit price</dt><dd>{formatVnd(reservation.unitPriceVnd)}</dd></div>
        <div><dt>Total price</dt><dd className="price">{formatVnd(reservation.totalPriceVnd)}</dd></div>
      </dl>
    </section>
    <section className="panel">
      <h2>{statusLabel[status]}</h2>
      {status === 'PENDING' && <>
        <p className="muted">Time remaining</p>
        <p className="timer" role="timer" aria-label="Time remaining">
          {Math.floor(seconds / 60)}:{String(seconds % 60).padStart(2, '0')}
        </p>
        {seconds === 0 && <p role="status">Checking reservation status…</p>}
        <div className="actions">
          <button disabled={busy || seconds === 0} onClick={() => act(confirmPayment)}>Simulate payment</button>
          <button className="secondary" disabled={busy || seconds === 0} onClick={() => act(cancelReservation)}>Cancel reservation</button>
        </div>
        {busy && <p role="status">Updating reservation…</p>}
      </>}
      {status === 'CONFIRMED' && <>
        <p role="status">{reservation.quantity} {reservation.quantity === 1 ? 'ticket issued' : 'tickets issued'}.</p>
        {terminal?.ticketIds && <ul className="identifiers">
          {terminal.ticketIds.map((id) => <li key={id}>{id}</li>)}
        </ul>}
        <Link className="button" to="/my-tickets">Go to My Tickets</Link>
      </>}
      {status === 'CANCELLED' && <p role="status">Your reservation has been cancelled and the tickets released.</p>}
      {status === 'EXPIRED' && <p role="status">Your hold has expired. Visit the event page to make another reservation.</p>}
    </section>
  </div>
}
