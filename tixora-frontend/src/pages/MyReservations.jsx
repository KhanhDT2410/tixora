import { useCallback, useEffect, useState } from 'react'
import { Link, useSearchParams } from 'react-router-dom'
import { cancelReservation, getReservations } from '../api/tixora'
import { ErrorMessage, Feedback } from '../components/Feedback'
import { useResource } from '../hooks/useResource'
import { useSubmission } from '../hooks/useSubmission'
import { formatDate, formatVnd } from '../utils/format'
import { Pagination } from '../components/Pagination'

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

  return <>
    <h1>My reservations</h1>
    <ErrorMessage error={error} />
    <Feedback resource={resource}>{({ data, receivedAt, roundTrip }) => <>
      {data.items.length === 0
        ? <section className="panel">
          <p>You have no reservations yet.</p>
          <Link className="button" to="/">Explore events</Link>
        </section>
        : <>
          <ReservationsList items={data.items} receivedAt={receivedAt} roundTrip={roundTrip}
            reload={resource.reload} busy={busy} onCancel={cancel} />
        </>}
      <Pagination page={page} size={size} itemCount={data.items.length} hasNext={data.hasNext}
        onNavigate={navigate} label="Reservation pages" />
    </>}
    </Feedback>
  </>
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

  return <div className="event-grid">{items.map((reservation) => {
    const deadline = receivedAt + Math.max(0,
      Date.parse(reservation.expiresAt) - Date.parse(reservation.serverTime) - roundTrip / 2)
    const seconds = Math.max(0, Math.ceil((deadline - clientNow) / 1000))
    const active = reservation.status === 'PENDING' && seconds > 0

    return <article className="panel" key={reservation.id}>
      <h2><Link to={'/events/' + reservation.eventId}>{reservation.eventName}</Link></h2>
      <dl className="details">
        <div><dt>Reservation ID</dt><dd>{reservation.id}</dd></div>
        <div><dt>Quantity</dt><dd>{reservation.quantity}</dd></div>
        <div><dt>Status</dt><dd>{statusLabel[reservation.status]}</dd></div>
        <div><dt>Created</dt><dd>{formatDate(reservation.createdAt)}</dd></div>
        <div><dt>Expires</dt><dd>{formatDate(reservation.expiresAt)}</dd></div>
        <div><dt>Total price</dt><dd>{formatVnd(reservation.totalPriceVnd)}</dd></div>
      </dl>
      {active && <p className="timer" role="timer" aria-label="Payment time remaining">
        Complete payment within {String(Math.floor(seconds / 60)).padStart(2, '0')}:
        {String(seconds % 60).padStart(2, '0')}
      </p>}
      {reservation.status === 'PENDING' && active && <div className="actions">
        <Link className="button" to={'/checkout/' + reservation.id}>Continue payment</Link>
        <button className="secondary" disabled={busy} onClick={() => onCancel(reservation.id)}>
          Cancel
        </button>
      </div>}
      {reservation.status === 'PENDING' && !active && <p role="status">Checking reservation status…</p>}
      {reservation.status === 'CONFIRMED' && <Link className="button" to="/my-tickets">View tickets</Link>}
      {reservation.status === 'EXPIRED' && <p role="status">This reservation has expired.</p>}
      {reservation.status === 'CANCELLED' && <p role="status">This reservation was cancelled.</p>}
    </article>
  })}</div>
}
