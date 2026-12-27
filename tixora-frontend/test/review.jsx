import { createRoot } from 'react-dom/client'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { AuthProvider } from '../src/auth/AuthContext'
import { keycloak } from '../src/auth/keycloak'
import { EventDetail } from '../src/pages/EventDetail'
import { EventList } from '../src/pages/EventList'
import { AdminEventForm } from '../src/pages/AdminEvents'

const root = createRoot(document.querySelector('#root'))
const wait = ms => new Promise(resolve => setTimeout(resolve, ms))
const assert = (value, message) => { if (!value) throw new Error(message) }
const event = {
  id: '1', version: 7, name: 'Test', location: 'Venue', description: 'Description',
  startsAt: '2027-03-20T12:00:00.123456Z', ticketPriceVnd: '100', totalCapacity: 5,
  soldQuantity: 0, heldQuantity: 0, remainingQuantity: 5, availabilityStatus: 'AVAILABLE',
}
const response = data => Response.json(data, { headers: { 'X-Server-Time': '2027-03-20T11:55:00Z' } })
let posts = 0
let reads = 0
let saved
let checks = 0

async function run() {
  Object.assign(keycloak, { authenticated: true, token: 'fixture', hasRealmRole: () => true, updateToken: async () => false })
  Date.now = () => Date.parse('2027-03-20T13:00:00Z')
  window.fetch = async (url, options) => {
    if (options.method === 'POST') {
      posts++
      throw new Error('Simulated connection failure')
    }
    if (options.method === 'PUT') {
      saved = { url, body: JSON.parse(options.body) }
      return Response.json({ code: 'EVENT_VERSION_CONFLICT', message: 'Stale edit' }, { status: 409 })
    }
    if (url.includes('/me/reservations')) {
      checks++
      if (checks === 1) throw new Error('Offline')
      return response({ items: [], hasNext: false })
    }
    if (url.includes('/events?')) return response({ items: [event], hasNext: false })
    if (url.endsWith('/events/1') && !url.includes('/admin/')) {
      reads++
      await wait(12000)
      assert(!options.signal.aborted, 'Slow request was aborted')
    }
    return response(event)
  }
  function show(path, route, element) {
    root.render(<AuthProvider><MemoryRouter key={path} initialEntries={[path]}>
      <Routes><Route path={route} element={element} /></Routes>
    </MemoryRouter></AuthProvider>)
  }
  show('/', '/', <EventList />)
  await wait(500)
  assert(document.querySelector('.sf-card') && !document.querySelector('.sf-card small'), 'Incorrect list cutoff')
  show('/events/1', '/events/:eventId', <EventDetail />)
  await wait(13000)
  const reserve = document.querySelector('form button')
  assert(reads === 1 && reserve && !reserve.disabled, 'Slow load or device clock blocked booking')
  reserve.click()
  await wait(300)
  assert(reserve.disabled, 'Unknown result allowed immediate resubmission')
  const check = document.querySelector('.notice button')
  check.click()
  await wait(300)
  assert(reserve.disabled, 'Failed verification unblocked booking')
  check.click()
  await wait(300)
  assert(!reserve.disabled && posts === 1, 'Recovery failed or automatically retried')
  show('/edit/1', '/edit/:eventId', <AdminEventForm />)
  await wait(500)
  document.querySelector('form').requestSubmit()
  await wait(300)
  assert(saved?.url.endsWith('?version=7'), 'Version missing')
  assert(saved.body.startsAt === event.startsAt, 'Unchanged timestamp lost precision')
  assert(document.querySelector('fieldset').disabled, 'Stale form still editable')
}

run().then(() => { document.querySelector('#result').textContent = 'PASS' })
  .catch(error => { document.querySelector('#result').textContent = 'FAIL ' + error.message })
