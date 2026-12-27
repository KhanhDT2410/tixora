import { useCallback } from 'react'
import { Link, useSearchParams } from 'react-router-dom'
import { getTickets } from '../api/tixora'
import { Feedback } from '../components/Feedback'
import { useResource } from '../hooks/useResource'
import { formatDate, formatVnd } from '../utils/format'
import { Pagination } from '../components/Pagination'
import '../styles/transactions.css'

export function MyTickets() {
  const [params, setParams] = useSearchParams()
  const rawPage = Number(params.get('page'))
  const page = Number.isInteger(rawPage) && rawPage >= 0 && rawPage <= 2147483647 ? rawPage : 0
  const rawSize = Number(params.get('size'))
  const size = [5, 10, 20, 50].includes(rawSize) ? rawSize : 10
  const load = useCallback((signal) => getTickets(page, size, signal), [page, size])
  const resource = useResource(load)

  function navigate(nextPage, nextSize = size) {
    const next = new URLSearchParams()
    if (nextPage) next.set('page', nextPage)
    if (nextSize !== 10) next.set('size', nextSize)
    setParams(next)
  }

  return <div className="tx-page">
    <Link className="back" to="/">← Explore events</Link>
    <h1>My tickets</h1>
    <Feedback resource={resource}>{(data) => <>
      {data.items.length === 0
        ? <section className="tx-empty">
          <p>You have no purchased tickets yet.</p>
          <Link className="tx-btn" to="/">Explore events</Link>
        </section>
        : <div className="tx-tickets-grid">{data.items.map((ticket) => <article key={ticket.ticketId} className="tx-ticket-card">
          <div className="tx-ticket-head">
            <h2><Link to={'/events/' + ticket.event.id}>{ticket.event.name}</Link></h2>
            <span className="tx-badge tx-badge-confirmed">Confirmed</span>
          </div>
          <p className="tx-meta-line">{ticket.event.location} · {formatDate(ticket.event.startsAt)}</p>
          <dl className="tx-details">
            <div><dt>Ticket ID</dt><dd className="tx-id">{ticket.ticketId}</dd></div>
            <div><dt>Reservation ID</dt><dd className="tx-id">{ticket.reservationId}</dd></div>
            <div><dt>Purchase price</dt><dd className="tx-price-val">{formatVnd(ticket.unitPriceVnd)}</dd></div>
            <div><dt>Confirmed</dt><dd>{formatDate(ticket.confirmedAt)}</dd></div>
          </dl>
        </article>)}</div>}
      <Pagination page={page} size={size} itemCount={data.items.length} hasNext={data.hasNext}
        onNavigate={navigate} label="Ticket pages" />
    </>}
    </Feedback>
  </div>
}
