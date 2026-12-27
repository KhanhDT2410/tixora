import { useCallback, useEffect, useState } from 'react'
import { Link, useParams } from 'react-router-dom'
import { cancelReservation, confirmPayment, getEvent, getReservation } from '../api/tixora'
import { ErrorMessage, Feedback } from '../components/Feedback'
import { useResource } from '../hooks/useResource'
import { useSubmission } from '../hooks/useSubmission'
import { formatDate, formatVnd } from '../utils/format'
import '../styles/transactions.css'

const statusLabel = {
  PENDING: 'Awaiting payment',
  CONFIRMED: 'Confirmed',
  CANCELLED: 'Cancelled',
  EXPIRED: 'Expired',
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
  const [verifiedVersion, setVerifiedVersion] = useState(0)

  const uncertain = Boolean(
    error && (error.status === 0 || (error.status >= 500 && !error.retryable)) && verifiedVersion === 0
  )

  function act(action) {
    submit(async () => {
      if (action === cancelReservation && !window.confirm('Cancel this reservation and release its tickets?')) return
      setVerifiedVersion(0)
      try {
        setTerminal(await action(reservationId))
      } catch (failure) {
        if (failure.status === 409) resource.reload()
        throw failure
      }
    })
  }

  function verifyStatus() {
    setVerifiedVersion((v) => v + 1)
    resource.reload()
  }

  return <div className="tx-page">
    <Link className="back" to="/">← Explore events</Link>
    <h1>Checkout</h1>
    <ErrorMessage error={error} />
    {uncertain && <div className="tx-notice-box tx-notice-warn" role="alert">
      <p>The request result could not be confirmed. Verify the reservation status before trying again.</p>
      <div className="tx-actions">
        <button className="tx-btn secondary" type="button" onClick={verifyStatus}>Check reservation status</button>
      </div>
    </div>}
    <Feedback resource={resource}>{({ reservation, receivedAt, roundTrip }) =>
      <ReservationSummary reservation={reservation} receivedAt={receivedAt} roundTrip={roundTrip}
        terminal={terminal} busy={busy} uncertain={uncertain} reload={resource.reload} act={act} />}
    </Feedback>
  </div>
}

function ReservationSummary({ reservation, receivedAt, roundTrip, terminal, busy, uncertain, reload, act }) {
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

  const badgeClass = 'tx-badge tx-badge-' + status.toLowerCase()

  return <div className="tx-checkout-grid">
    <section className="tx-card">
      <Feedback resource={event}>{(details) => <>
        <h2><Link to={'/events/' + details.id}>{details.name}</Link></h2>
        <p className="tx-meta-line">{details.location} · {formatDate(details.startsAt)}</p>
      </>}</Feedback>
      <dl className="tx-details">
        <div><dt>Reservation ID</dt><dd className="tx-id">{reservation.id}</dd></div>
        <div><dt>Expires</dt><dd>{formatDate(reservation.expiresAt)}</dd></div>
        <div><dt>Quantity</dt><dd>{reservation.quantity}</dd></div>
        <div><dt>Unit price</dt><dd>{formatVnd(reservation.unitPriceVnd)}</dd></div>
        <div><dt>Total price</dt><dd className="tx-price-val">{formatVnd(reservation.totalPriceVnd)}</dd></div>
      </dl>
    </section>

    <section className="tx-card tx-action-card">
      <span className={badgeClass}>{statusLabel[status]}</span>
      <h2>{statusLabel[status]}</h2>
      {status === 'PENDING' && <>
        <p className="tx-meta-line">Time remaining</p>
        <p className="tx-timer" role="timer" aria-label="Time remaining">
          {Math.floor(seconds / 60)}:{String(seconds % 60).padStart(2, '0')}
        </p>
        {seconds === 0 && <p className="tx-status-text" role="status">Checking reservation status…</p>}
        <p className="tx-meta-line">Simulated payment for assessment purposes. No real charge is made.</p>
        <div className="tx-actions">
          <button className="tx-btn" disabled={busy || seconds === 0 || uncertain} onClick={() => act(confirmPayment)}>
            Simulate payment
          </button>
          <button className="tx-btn secondary" disabled={busy || seconds === 0 || uncertain} onClick={() => act(cancelReservation)}>
            Cancel reservation
          </button>
        </div>
        {busy && <p className="tx-status-text" role="status">Updating reservation…</p>}
      </>}
      {status === 'CONFIRMED' && <>
        <div className="tx-notice-box tx-notice-success" role="status">
          <p>{reservation.quantity} {reservation.quantity === 1 ? 'ticket issued' : 'tickets issued'}.</p>
        </div>
        {terminal?.ticketIds && <ul className="tx-ids-list">
          {terminal.ticketIds.map((id) => <li key={id}>{id}</li>)}
        </ul>}
        <div className="tx-actions">
          <Link className="tx-btn" to="/my-tickets">Go to My Tickets</Link>
        </div>
      </>}
      {status === 'CANCELLED' && <div className="tx-notice-box" role="status">
        <p>Your reservation has been cancelled and the tickets released.</p>
      </div>}
      {status === 'EXPIRED' && <div className="tx-notice-box tx-notice-warn" role="status">
        <p>Your hold has expired. Visit the event page to make another reservation.</p>
      </div>}
    </section>
  </div>
}
