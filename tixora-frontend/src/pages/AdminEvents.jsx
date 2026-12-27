import { useCallback, useState } from 'react'
import { Link, useLocation, useNavigate, useParams } from 'react-router-dom'
import { getAdminEvent, getInventory, saveEvent } from '../api/tixora'
import { ErrorMessage, Feedback, Inventory } from '../components/Feedback'
import { useResource } from '../hooks/useResource'
import { useSubmission } from '../hooks/useSubmission'
import { eventStart, toVietnamInput } from '../utils/format'
import '../styles/transactions.css'
import '../styles/admin.css'

export function AdminEventForm() {
  const { eventId } = useParams()
  return <div className="tx-page">
    <Link className="back" to="/admin/events">← Manage events</Link>
    <h1>{eventId ? 'Edit event' : 'Create event'}</h1>
    {eventId ? <EditEvent key={eventId} eventId={eventId} /> : <EventForm key="new" />}
  </div>
}

function EditEvent({ eventId }) {
  const load = useCallback((signal) => getAdminEvent(eventId, signal), [eventId])
  const resource = useResource(load)
  return <Feedback resource={resource}>{(event) => <EventForm event={event} />}</Feedback>
}

const fields = [
  { name: 'name', label: 'Event name', maxLength: 200 },
  { name: 'description', label: 'Description', maxLength: 2000 },
  { name: 'location', label: 'Location', maxLength: 255 },
  { name: 'startsAt', label: 'Start time (Vietnam time)', type: 'datetime-local', step: 1 },
  { name: 'ticketPriceVnd', label: 'Ticket price (VND)', inputMode: 'numeric', pattern: '[1-9][0-9]{0,18}', maxLength: 19 },
  { name: 'totalCapacity', label: 'Total capacity', type: 'number', min: 1, max: 2147483647, step: 1 },
]

function EventForm({ event }) {
  const navigate = useNavigate()
  const { busy, error, submit } = useSubmission()
  const [savedEvent, setSavedEvent] = useState(event)
  const [saved, setSaved] = useState(false)

  function handleSubmit(submission) {
    submission.preventDefault()
    const data = Object.fromEntries(new FormData(submission.currentTarget))
    setSaved(false)
    submit(async () => {
      const result = await saveEvent(event?.id, {
        ...data,
        startsAt: eventStart(data.startsAt, savedEvent?.startsAt),
        totalCapacity: Number(data.totalCapacity),
      }, savedEvent?.version)
      if (!event) {
        navigate('/admin/events/' + result.id + '/inventory', { state: { created: true }, replace: true })
      } else {
        setSavedEvent(result)
        setSaved(true)
      }
    })
  }

  return <div className={savedEvent ? 'tx-checkout-grid' : 'tx-form-width'}>
    <form className="tx-card" onSubmit={handleSubmit} onChange={() => setSaved(false)}>
      <ErrorMessage error={error} />
      {saved && <div className="tx-notice-box tx-notice-success" role="status"><p>Event updated.</p></div>}
      {error?.code === 'EVENT_VERSION_CONFLICT' &&
        <button className="tx-btn secondary" type="button" onClick={() => window.location.reload()}>
          Discard local edits and reload
        </button>}
      <fieldset disabled={busy || error?.code === 'EVENT_VERSION_CONFLICT'}>
        <legend className="visually-hidden">Event information</legend>
        {fields.map(({ name, label, ...attributes }) => {
          const id = 'form-' + name
          const errorId = id + '-error'
          const defaultValue = name === 'startsAt' && event ? toVietnamInput(event.startsAt) : event?.[name]
          const fieldMessages = error?.fieldErrors?.filter((field) => field.field === name).map((field) => field.message) ?? []
          const invalid = fieldMessages.length > 0
          return <div className="tx-field" key={name}>
            <label htmlFor={id}>{label}</label>
            {name === 'description'
              ? <textarea id={id} name={name} rows={5} required defaultValue={defaultValue}
                  aria-invalid={invalid} aria-describedby={invalid ? errorId : undefined} {...attributes} />
              : <input id={id} name={name} required defaultValue={defaultValue}
                  aria-invalid={invalid} aria-describedby={invalid ? errorId : undefined} {...attributes} />}
            {invalid && <p className="tx-feedback tx-feedback-error" id={errorId} role="alert">{fieldMessages.join(' ')}</p>}
          </div>
        })}
        <button className="tx-btn" type="submit">{busy ? 'Saving…' : event ? 'Save changes' : 'Create event'}</button>
      </fieldset>
    </form>
    {savedEvent && <section className="tx-card tx-action-card">
      <h2>Inventory at last save or load</h2>
      <Inventory inventory={savedEvent} />
      <div className="tx-actions-row">
        <Link className="tx-btn secondary" to={'/admin/events/' + savedEvent.id + '/inventory'}>View current inventory</Link>
      </div>
    </section>}
  </div>
}

export function AdminInventory() {
  const { eventId } = useParams()
  const { state } = useLocation()
  const load = useCallback(async (signal) => {
    const [event, inventory] = await Promise.all([getAdminEvent(eventId, signal), getInventory(eventId, signal)])
    return { event, inventory }
  }, [eventId])
  const resource = useResource(load)
  return <div className="tx-page">
    <Link className="back" to="/admin/events">← Manage events</Link>
    <h1>Event inventory</h1>
    {state?.created && <div className="tx-notice-box tx-notice-success" role="status"><p>Event created.</p></div>}
    <Feedback resource={resource}>{({ event, inventory }) => <section className="tx-card tx-form-width">
      <h2>{event.name}</h2>
      <Inventory inventory={inventory} />
      <div className="tx-actions-row">
        <button className="tx-btn secondary" onClick={resource.reload}>Refresh inventory</button>
        <Link className="tx-btn" to={'/admin/events/' + eventId + '/edit'}>Edit event</Link>
      </div>
    </section>}</Feedback>
  </div>
}
