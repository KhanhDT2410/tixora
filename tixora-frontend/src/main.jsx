import { createRoot } from 'react-dom/client'
import { BrowserRouter, Link, Navigate, Route, Routes } from 'react-router-dom'
import { AuthProvider } from './auth/AuthContext'
import { initializeAuth, takeReturnPath } from './auth/keycloak'
import { Layout, RequireRole } from './components/Layout'
import { EventList } from './pages/EventList'
import { EventDetail } from './pages/EventDetail'
import { Checkout } from './pages/Checkout'
import { MyReservations } from './pages/MyReservations'
import { MyTickets } from './pages/MyTickets'
import { AdminEventForm, AdminInventory } from './pages/AdminEvents'
import './styles/app.css'

const root = createRoot(document.getElementById('root'))
root.render(<main className="container main"><p role="status">Loading Tixora…</p></main>)

let initializationFailed = false
try {
  await initializeAuth()
} catch {
  initializationFailed = true
}
const callbackTarget = window.location.pathname === '/auth/callback' ? takeReturnPath() : '/'

root.render(<AuthProvider initializationFailed={initializationFailed}>
  <BrowserRouter>
    <Routes>
      <Route element={<Layout />}>
        <Route index element={<EventList />} />
        <Route path="events/:eventId" element={<EventDetail />} />
        <Route path="auth/callback" element={<Navigate to={callbackTarget} replace />} />
        <Route element={<RequireRole role="user" />}>
          <Route path="checkout/:reservationId" element={<Checkout />} />
          <Route path="my-reservations" element={<MyReservations />} />
          <Route path="my-tickets" element={<MyTickets />} />
        </Route>
        <Route element={<RequireRole role="admin" />}>
          <Route path="admin/events" element={<EventList admin />} />
          <Route path="admin/events/new" element={<AdminEventForm />} />
          <Route path="admin/events/:eventId/edit" element={<AdminEventForm />} />
          <Route path="admin/events/:eventId/inventory" element={<AdminInventory />} />
        </Route>
        <Route path="*" element={<div className="tx-page"><section className="tx-empty">
          <span className="tx-badge tx-badge-cancelled">404</span>
          <h1>Page not found</h1>
          <p>The page you requested does not exist.</p>
          <Link className="tx-btn" to="/">Explore events</Link>
        </section></div>} />
      </Route>
    </Routes>
  </BrowserRouter>
</AuthProvider>)
