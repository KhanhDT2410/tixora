import { useCallback, useEffect, useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router-dom'
import { getEvent, reserve } from '../api/tixora'
import { useAuth } from '../auth/AuthContext'
import { ErrorMessage, Feedback } from '../components/Feedback'
import { useResource } from '../hooks/useResource'
import { useSubmission } from '../hooks/useSubmission'
import { formatDate, formatVnd } from '../utils/format'

export function EventDetail() {
  const { eventId } = useParams()
  const load = useCallback((signal) => getEvent(eventId, signal), [eventId])
  const resource = useResource(load)
  useEffect(() => {
    const timer = setInterval(resource.reload, 10000)
    return () => clearInterval(timer)
  }, [resource.reload])
  return <>
    <Link className="back" to="/">← Explore events</Link>
    <Feedback resource={resource}>{(event) => <EventBooking key={event.id} event={event} />}</Feedback>
  </>
}

function EventBooking({ event }) {
  const { authenticated, user, authenticate } = useAuth()
  const navigate = useNavigate()
  const [quantity, setQuantity] = useState(1)
  const [now, setNow] = useState(Date.now)
  const { busy, error, submit } = useSubmission()
  const started = Date.parse(event.startsAt) <= now || error?.code === 'EVENT_STARTED'
  const availability = event.availabilityStatus
    || (event.remainingQuantity > 0 ? 'AVAILABLE' : 'SOLD_OUT')
  const soldOut = availability === 'SOLD_OUT'
  const temporarilyUnavailable = availability === 'TEMPORARILY_UNAVAILABLE'
  const maxQuantity = Math.min(4, event.remainingQuantity)
  const ambiguous = error && (error.status === 0 || error.status >= 500 && !error.retryable)

  useEffect(() => {
    if (started) return
    const timer = setTimeout(() => setNow(Date.now()), Math.min(Date.parse(event.startsAt) - now, 60000))
    return () => clearTimeout(timer)
  }, [event.startsAt, now, started])

  return <div className="split">
    <article className="panel">
      <p className="event-date">{formatDate(event.startsAt)}</p>
      <h1>{event.name}</h1>
      <p className="muted">{event.location}</p>
      <h2>About this event</h2>
      <p className="description">{event.description}</p>
    </article>
    <section className="panel">
      <h2>Tickets</h2>
      <p className="price">{formatVnd(event.ticketPriceVnd)} <span>per ticket</span></p>
      <p>{event.remainingQuantity} remaining</p>
      <ErrorMessage error={error} />
      {ambiguous && <p className="notice">A hold may have been created. Wait for it to expire before submitting another request.</p>}
      {started ? <p className="notice">This event has started.</p>
        : temporarilyUnavailable ? <div className="notice">
          <p>All remaining tickets are currently reserved by other customers. Some tickets may become available again if payment is not completed. Please try again shortly.</p>
          <p lang="vi">Tất cả vé còn lại đang được khách hàng khác giữ chỗ để thanh toán. Vé có thể được mở bán lại nếu giao dịch không hoàn tất. Vui lòng thử lại sau.</p>
        </div>
        : soldOut ? <p className="notice">This event is sold out.</p>
        : authenticated && !user ? <p className="notice">Ticket reservations require the USER role.</p>
        : <form onSubmit={(submission) => {
          submission.preventDefault()
          if (!authenticated) {
            authenticate('login', '/events/' + event.id)
            return
          }
          submit(async () => {
            const reservation = await reserve({ eventId: event.id, quantity })
            navigate('/checkout/' + reservation.id)
          })
        }}>
          <label htmlFor="quantity">Quantity</label>
          <select id="quantity" value={quantity} disabled={busy || ambiguous}
            onChange={(change) => setQuantity(Number(change.target.value))}>
            {Array.from({ length: maxQuantity }, (_, index) =>
              <option key={index + 1}>{index + 1}</option>)}
          </select>
          <button disabled={busy || ambiguous} type="submit">{busy ? 'Reserving…'
            : authenticated ? 'Reserve tickets' : 'Sign in to reserve'}</button>
        </form>}
    </section>
  </div>
}
