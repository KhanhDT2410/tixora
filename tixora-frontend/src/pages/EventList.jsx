import { useCallback, useEffect, useState } from 'react'
import { Link, useSearchParams } from 'react-router-dom'
import { listAdminEvents, listEvents } from '../api/tixora'
import { Feedback } from '../components/Feedback'
import { Pagination } from '../components/Pagination'
import { useResource } from '../hooks/useResource'
import { formatDate, formatVnd } from '../utils/format'

import { EventPoster } from '../components/EventPoster'
import '../styles/storefront.css'
import '../styles/transactions.css'
import '../styles/admin.css'

export function EventList({ admin = false }) {
  const [params, setParams] = useSearchParams()
  const query = params.get('q') || ''
  const rawPage = Number(params.get('page'))
  const page = Number.isInteger(rawPage) && rawPage >= 0 && rawPage <= 2147483647 ? rawPage : 0
  const rawSize = Number(params.get('size'))
  const size = [5, 10, 20, 50].includes(rawSize) ? rawSize : 10
  const load = useCallback(
    (signal) => (admin ? listAdminEvents(query, page, size, signal) : listEvents(query, page, size, signal)),
    [admin, query, page, size],
  )
  const resource = useResource(load, { keepDataOnRefresh: !admin })
  const [pendingSearch, setPendingSearch] = useState(null)
  const [announcement, setAnnouncement] = useState('')

  useEffect(() => {
    if (pendingSearch === null || pendingSearch !== query || page !== 0 || resource.loading) return
    if (resource.data) {
      const count = resource.data.items.length
      setAnnouncement(count === 0 ? 'No matching events on this page.'
        : count + (count === 1 ? ' event' : ' events') + ' on this page.')
    }
    setPendingSearch(null)
  }, [pendingSearch, query, page, resource.loading, resource.data])

  useEffect(() => {
    if (admin) return undefined
    const timer = setInterval(resource.reload, 10000)
    return () => clearInterval(timer)
  }, [admin, resource.reload])

  function navigate(search, nextPage, nextSize = size) {
    const next = new URLSearchParams()
    if (search) next.set('q', search)
    if (nextPage) next.set('page', nextPage)
    if (nextSize !== 10) next.set('size', nextSize)
    setParams(next)
  }

  return <div className={admin ? 'tx-page' : 'storefront'}>
    {admin ? <div className="tx-admin-head">
      <h1>Manage events</h1>
      <Link className="tx-btn" to="/admin/events/new">Create event</Link>
    </div> : <header className="sf-hero">
      <div className="sf-intro">
        <p>Your city. Your stage.</p>
        <h1>LESS SCROLL.<br />MORE <mark>LIVE.</mark></h1>
        <p className="sf-intro-copy" lang="vi">Những khoảnh khắc đáng nhớ không nằm trên màn hình. Khám phá sự kiện và sống hết mình cùng Tixora.</p>
        <a className="sf-button" href="#events">Explore events ↓</a>
      </div>
      <div className="sf-art" aria-hidden="true"><strong>FEEL<br />THE<br />MOMENT.</strong></div>
    </header>}
    {!admin && <div className="sf-ticker">LIVE MUSIC ✳ CULTURE ✳ ART ✳ SPORTS ✳ GOOD TIMES</div>}
    <section id={admin ? undefined : 'events'} className={admin ? undefined : 'sf-results'} aria-label="Event results">
      {!admin && <h2>What’s on.</h2>}
      <SearchForm key={query} query={query} onSearch={(value) => {
        if (!admin) {
          setAnnouncement('')
          setPendingSearch(value)
        }
        navigate(value, 0)
      }} />
      {!admin && <p className="visually-hidden" role="status">{announcement}</p>}
      <Feedback resource={resource}>{({ items, hasNext }) => <>
        {items.length === 0
          ? <div className="tx-empty">
            <p>{query ? 'No events match your search on this page.' : 'There are no events on this page.'}</p>
          </div>
          : <div className={admin ? 'tx-admin-grid' : 'sf-grid'}>
            {items.map(event => admin
              ? <AdminEventCard key={event.id} event={event} />
              : <PublicEventCard key={event.id} event={event} eventList={{ q: query, page, size }} />)}
          </div>}
        <Pagination page={page} size={size} itemCount={items.length} hasNext={hasNext}
          onNavigate={(nextPage, nextSize) => navigate(query, nextPage, nextSize)}
          label="Event pages" />
      </>}</Feedback>
    </section>
  </div>
}

function PublicEventCard({ event, eventList }) {
  const availability = {
    TEMPORARILY_UNAVAILABLE: 'Temporarily unavailable',
    SOLD_OUT: 'Sold out',
  }[event.availabilityStatus] ?? (event.remainingQuantity === 0 && !event.availabilityStatus
    ? 'Hiện không còn vé khả dụng' : event.remainingQuantity + ' remaining')

  return <article className="sf-card">
    <EventPoster event={event} />
    <div className="sf-info">
      <time dateTime={event.startsAt}>{formatDate(event.startsAt)}</time>
      <h3><Link to={'/events/' + event.id} state={{ eventList }}>{event.name}</Link></h3>
      <p>{event.location}</p>
      <div className="sf-meta">
        <strong>{formatVnd(event.ticketPriceVnd)}</strong>
        <span>{availability}</span>
      </div>
      {Date.parse(event.startsAt) <= Date.now() && <small>Event has started</small>}
    </div>
  </article>
}

function AdminEventCard({ event }) {
  const editPath = '/admin/events/' + event.id + '/edit'
  return <article className="tx-admin-card">
    <div className="tx-admin-date">{formatDate(event.startsAt)}</div>
    <div className="tx-admin-body">
      <h2><Link to={editPath}>{event.name}</Link></h2>
      <p className="tx-meta-line">{event.location}</p>
      <div className="tx-admin-price">{formatVnd(event.ticketPriceVnd)}</div>
      <p className="tx-meta-line">
        Capacity: {event.totalCapacity} · Sold: {event.soldQuantity} · Held: {event.heldQuantity} · Remaining: {event.remainingQuantity}
      </p>
      <div className="tx-admin-links">
        <Link className="tx-btn secondary" to={editPath}>Edit event</Link>
        <Link className="tx-btn" to={'/admin/events/' + event.id + '/inventory'}>View inventory</Link>
      </div>
    </div>
  </article>
}

function SearchForm({ query, onSearch }) {
  const [draft, setDraft] = useState(query)
  return <form className="search" role="search" onSubmit={(event) => {
    event.preventDefault()
    onSearch(draft.trim())
  }}>
    <label htmlFor="event-search">Event name</label>
    <div className="search-controls">
      <input id="event-search" type="search" maxLength={200} value={draft}
        placeholder="Search by event name" onChange={(event) => setDraft(event.target.value)} />
      <button type="submit">Search</button>
      {query && <button type="button" className="secondary" onClick={() => onSearch('')}>Clear</button>}
    </div>
  </form>
}
