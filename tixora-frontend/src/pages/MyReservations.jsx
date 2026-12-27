import { useCallback, useEffect, useState } from 'react'
import { Link, useSearchParams } from 'react-router-dom'
import { cancelReservation, getReservations } from '../api/tixora'
import { ErrorMessage, Feedback } from '../components/Feedback'
import { useResource } from '../hooks/useResource'
import { useSubmission } from '../hooks/useSubmission'
import { formatDate, formatVnd } from '../utils/format'
import { Pagination } from '../components/Pagination'
import '../styles/transactions.css'

const statusLabel = {
  PENDING: 'Awaiting payment',
  CONFIRMED: 'Confirmed',
  CANCELLED: 'Cancelled',
  EXPIRED: 'Expired',
}

export function MyReservations() {
  const [params, setParams] = useSearchParams()
  const rawPage = Number(params.get('page'))
  const page = Number.isInteger(rawPage) && rawPage >= 0 && rawPage <= 2147483647 ? rawPage : 0
  const rawSize = Number(params.get('size'))
  const size = [5, 10, 20, 50].includes(rawSize) ? rawSize : 10
  const load = useCallback((signal) => getReservations(page, size, signal), [page, size])
  const resource = useResource(load)
  const { busy, error, submit } = useSubmission()

  function navigate(nextPage, nextSize = size) {
    const next = new URLSearchParams()
    if (nextPage) next.set('page', nextPage)
    if (nextSize !== 10) next.set('size', nextSize)
    setParams(next)
  }

  function cancel(id) {
    if (!window.confirm('Cancel this reservation and release its tickets?')) return
    submit(async () => {
      try {
        await cancelReservation(id)
        resource.reload()
      } catch (failure) {
        if (failure.status === 409) resource.reload()
        throw failure
      }
    })
  }

  return <div className="tx-page">
    <Link className="back" to="/">← Explore events</Link>
    <h1>My reservations</h1>
    <ErrorMessage error={error} />
    <Feedback resource={resource}>{({ data, receivedAt, roundTrip }) => <>
      {data.items.length === 0
        ? <section className="tx-empty">
          <p>You have no reservations yet.</p>
          <Link className="tx-btn" to="/">Explore events</Link>
        </section>
        : <ReservationsList items={data.items} receivedAt={receivedAt} roundTrip={roundTrip}
          reload={resource.reload} busy={busy} onCancel={cancel} />}
      <Pagination page={page} size={size} itemCount={data.items.length} hasNext={data.hasNext}
        onNavigate={navigate} label="Reservation pages" />
    </>}
    </Feedback>
  </div>
}

function ReservationsList({ items, receivedAt, roundTrip, reload, busy, onCancel }) {
  const [clientNow, setClientNow] = useState(() => performance.now())
  const pending = items.filter((reservation) => reservation.status === 'PENDING')
  const deadlines = pending.map((reservation) => receivedAt + Math.max(0,
    Date.parse(reservation.expiresAt) - Date.parse(reservation.serverTime) - roundTrip / 2))
  const nextDeadline = deadlines.reduce((earliest, deadline) => Math.min(earliest, deadline), Infinity)

  useEffect(() => {
    if (pending.length === 0) return undefined
    const interval = setInterval(() => setClientNow(performance.now()), 250)
    return () => clearInterval(interval)
  }, [pending.length])

  useEffect(() => {
    if (!Number.isFinite(nextDeadline)) return undefined
    const delay = Math.max(0, nextDeadline - performance.now()) + roundTrip / 2
    const timer = setTimeout(reload, delay)
    return () => clearTimeout(timer)
  }, [nextDeadline, roundTrip, reload])

  return <div className="tx-tickets-grid">{items.map((reservation) => {
    const deadline = receivedAt + Math.max(0,
      Date.parse(reservation.expiresAt) - Date.parse(reservation.serverTime) - roundTrip / 2)
    const seconds = Math.max(0, Math.ceil((deadline - clientNow) / 1000))
    const active = reservation.status === 'PENDING' && seconds > 0
    const badgeClass = 'tx-badge tx-badge-' + reservation.status.toLowerCase()

    return <article className="tx-ticket-card" key={reservation.id}>
      <div className="tx-ticket-head">
        <h2><Link to={'/events/' + reservation.eventId}>{reservation.eventName}</Link></h2>
        <span className={badgeClass}>{statusLabel[reservation.status]}</span>
      </div>
      <dl className="tx-details">
        <div><dt>Reservation ID</dt><dd className="tx-id">{reservation.id}</dd></div>
        <div><dt>Quantity</dt><dd>{reservation.quantity}</dd></div>
        <div><dt>Created</dt><dd>{formatDate(reservation.createdAt)}</dd></div>
        <div><dt>Expires</dt><dd>{formatDate(reservation.expiresAt)}</dd></div>
        <div><dt>Total price</dt><dd className="tx-price-val">{formatVnd(reservation.totalPriceVnd)}</dd></div>
      </dl>
      {active && <>
        <p className="tx-status-text">Complete payment within</p>
        <p className="tx-timer" role="timer" aria-label="Payment time remaining">
          {String(Math.floor(seconds / 60)).padStart(2, '0')}:
          {String(seconds % 60).padStart(2, '0')}
        </p>
      </>}
      {reservation.status === 'PENDING' && active && <div className="tx-actions">
        <Link className="tx-btn" to={'/checkout/' + reservation.id}>Continue payment</Link>
        <button className="tx-btn secondary" disabled={busy} onClick={() => onCancel(reservation.id)}>
          Cancel
        </button>
      </div>}
      {reservation.status === 'PENDING' && !active && <p className="tx-status-text" role="status">Checking reservation status…</p>}
      {reservation.status === 'CONFIRMED' && <div className="tx-actions">
        <Link className="tx-btn" to="/my-tickets">View tickets</Link>
      </div>}
      {reservation.status === 'EXPIRED' && <div className="tx-notice-box tx-notice-warn" role="status">
        <p>This reservation has expired.</p>
      </div>}
      {reservation.status === 'CANCELLED' && <div className="tx-notice-box" role="status">
        <p>This reservation was cancelled.</p>
      </div>}
    </article>
  })}</div>
}
