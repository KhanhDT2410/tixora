import { useCallback, useEffect, useState } from 'react'
import { Link, useSearchParams } from 'react-router-dom'
import { listEvents } from '../api/tixora'
import { Feedback } from '../components/Feedback'
import { Pagination } from '../components/Pagination'
import { useResource } from '../hooks/useResource'
import { formatDate, formatVnd } from '../utils/format'

export function EventList({ admin = false }) {
  const [params, setParams] = useSearchParams()
  const query = params.get('q') || ''
  const rawPage = Number(params.get('page'))
  const page = Number.isInteger(rawPage) && rawPage >= 0 && rawPage <= 2147483647 ? rawPage : 0
  const rawSize = Number(params.get('size'))
  const size = [5, 10, 20, 50].includes(rawSize) ? rawSize : 10
  const load = useCallback((signal) => listEvents(query, page, size, signal), [query, page, size])
  const resource = useResource(load)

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

  return <>
    <div className={admin ? 'heading-row' : 'hero'}>
      <h1>{admin ? 'Manage events' : 'Explore events'}</h1>
      {admin && <Link className="button" to="/admin/events/new">Create event</Link>}
      {!admin && <SearchForm key={query} query={query} onSearch={(value) => navigate(value, 0)} />}
    </div>
    {admin && <SearchForm key={query} query={query} onSearch={(value) => navigate(value, 0)} />}
    <section aria-label="Event results">
      <Feedback resource={resource}>{({ items, hasNext }) => <>
        {items.length === 0
          ? <p className="notice">{query ? 'No events match your search on this page.' : 'There are no events on this page.'}</p>
          : <div className="event-grid">{items.map((event) => <article className="event-card" key={event.id}>
            <div className="event-date">{formatDate(event.startsAt)}</div>
            <div className="event-card-body">
              <h2><Link to={admin ? '/admin/events/' + event.id + '/edit' : '/events/' + event.id}>{event.name}</Link></h2>
              <p className="muted">{event.location}</p>
              <div className="card-meta">
                <strong>{formatVnd(event.ticketPriceVnd)}</strong>
                {!admin && <span className="availability">
                  {event.availabilityStatus === 'TEMPORARILY_UNAVAILABLE'
                    ? 'Temporarily unavailable'
                    : event.availabilityStatus === 'SOLD_OUT'
                      ? 'Sold out'
                      : event.remainingQuantity + ' remaining'}
                </span>}
              </div>
              {admin && <div className="actions">
                <Link to={'/admin/events/' + event.id + '/edit'}>Edit event</Link>
                <Link to={'/admin/events/' + event.id + '/inventory'}>View inventory</Link>
              </div>}
            </div>
          </article>)}</div>}
        <Pagination page={page} size={size} itemCount={items.length} hasNext={hasNext}
          onNavigate={(nextPage, nextSize) => navigate(query, nextPage, nextSize)}
          label="Event pages" />
      </>}</Feedback>
    </section>
  </>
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
