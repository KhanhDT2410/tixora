import { useCallback, useEffect, useState } from 'react'
import { Link, useLocation, useNavigate, useParams } from 'react-router-dom'
import { getEvent, reserve } from '../api/tixora'
import { useAuth } from '../auth/AuthContext'
import { ErrorMessage, Feedback } from '../components/Feedback'
import { useResource } from '../hooks/useResource'
import { useSubmission } from '../hooks/useSubmission'
import { formatDate, formatVnd } from '../utils/format'

import { EventPoster } from '../components/EventPoster'
import '../styles/storefront.css'

export function EventDetail() {
  const { eventId } = useParams()
  return <EventPage key={eventId} eventId={eventId} />
}

function EventPage({ eventId }) {
  const { state } = useLocation()
  const listParams = new URLSearchParams()
  const context = state?.eventList
  if (typeof context?.q === 'string' && context.q.length <= 200) listParams.set('q', context.q)
  if (Number.isInteger(context?.page) && context.page > 0 && context.page <= 2147483647) {
    listParams.set('page', context.page)
  }
  if ([5, 10, 20, 50].includes(context?.size)) listParams.set('size', context.size)
  const listQuery = listParams.toString()
  const submission = useSubmission()
  const load = useCallback((signal) => getEvent(eventId, signal), [eventId])
  const resource = useResource(load, { keepDataOnRefresh: true })
  useEffect(() => {
    const timer = setInterval(resource.reload, 10000)
    return () => clearInterval(timer)
  }, [resource.reload])
  return <div className="storefront sf-detail">
    <Link className="back" to={{ pathname: '/', search: listQuery ? '?' + listQuery : '', hash: '#events' }}>← Explore events</Link>
    <Feedback resource={resource}>{(event) => <EventBooking key={event.id} event={event} submission={submission} />}</Feedback>
  </div>
}

function EventBooking({ event, submission }) {
  const { authenticated, user, authenticate } = useAuth()
  const navigate = useNavigate()
  const [selected, setQuantity] = useState(1)
  const [now, setNow] = useState(Date.now)
  const { busy, error, submit } = submission
  const started = Date.parse(event.startsAt) <= now || error?.code === 'EVENT_STARTED'
  const availability = event.availabilityStatus
  const soldOut = availability === 'SOLD_OUT'
  const temporarilyUnavailable = availability === 'TEMPORARILY_UNAVAILABLE'
  const maxQuantity = Math.min(4, event.remainingQuantity)
  // There is no selectable quantity at zero stock. Start at one when tickets return.
  const quantity = Math.min(selected, Math.max(1, maxQuantity))
  if (quantity !== selected) setQuantity(quantity)
  const ambiguous = error && (error.status === 0 || error.status >= 500 && !error.retryable)

  useEffect(() => {
    if (started) return
    const timer = setTimeout(() => setNow(Date.now()), Math.min(Date.parse(event.startsAt) - now, 60000))
    return () => clearTimeout(timer)
  }, [event.startsAt, now, started])

  return <div className="sf-detail-grid">
    <article>

      <h1>{event.name}</h1>
      <EventPoster event={event} />
      <dl className="sf-facts">
        <div><dt>Date &amp; time</dt><dd>{formatDate(event.startsAt)}</dd></div>
        <div><dt>Location</dt><dd>{event.location}</dd></div>
      </dl>
      <h2>About this event</h2>
      <p className="description">{event.description}</p>
    </article>
    <section className="sf-ticket">
      <h2>Get your ticket.</h2>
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
        : maxQuantity === 0 ? <p className="notice" lang="vi">Hiện không còn vé khả dụng</p>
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
          <p className="sf-total">Total <strong>{formatVnd(BigInt(event.ticketPriceVnd) * BigInt(quantity))}</strong></p>
          <button className="sf-button" disabled={busy || ambiguous} type="submit">{busy ? 'Reserving…'
            : authenticated ? 'Reserve tickets' : 'Sign in to reserve'}</button>
        </form>}
    </section>
  </div>
}
