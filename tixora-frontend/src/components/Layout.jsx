import { Link, NavLink, Outlet, useLocation } from 'react-router-dom'
import { useAuth } from '../auth/AuthContext'

export function Layout() {
  const auth = useAuth()
  const { pathname, search, hash } = useLocation()
  const here = pathname + search + hash

  return <>
    <a className="skip" href="#main">Skip to content</a>
    <header className="tx-header">
      <div className="tx-bar">
        <Link className="tx-wordmark" to="/" aria-label="Tixora home">tixora<span aria-hidden="true">.</span></Link>
        <nav aria-label="Main navigation">
          <NavLink end to="/">Explore events</NavLink>
          {auth.user && <NavLink to="/my-reservations">My reservations</NavLink>}
          {auth.user && <NavLink to="/my-tickets">My tickets</NavLink>}
          {auth.admin && <NavLink to="/admin/events">Manage events</NavLink>}
        </nav>
        <div className="tx-auth">
          {auth.authenticated
            ? <button className="secondary" onClick={() => auth.authenticate('logout')}>Sign out</button>
            : <>
              <button className="secondary" onClick={() => auth.authenticate('login', here)}>Sign in</button>
              <button onClick={() => auth.authenticate('register', here)}>Register</button>
            </>}
        </div>
      </div>
    </header>
    <main id="main" tabIndex="-1" className="container main">
      {auth.error && <p className="tx-feedback tx-feedback-error" role="alert">{auth.error}</p>}
      <Outlet />
    </main>
    <footer className="tx-footer"><div className="tx-bar"><Link className="tx-wordmark" to="/" aria-label="Tixora home">tixora<span aria-hidden="true">.</span></Link></div></footer>
  </>
}

export function RequireRole({ role }) {
  const auth = useAuth()
  const { pathname, search } = useLocation()
  if (!auth.authenticated) return <div className="tx-page"><section className="tx-empty">
    <h1>Sign in to continue</h1>
    <p>Sign in with your Tixora account to access this page.</p>
    <button className="tx-btn" onClick={() => auth.authenticate('login', pathname + search)}>Sign in</button>
  </section></div>
  if (!auth[role]) return <div className="tx-page"><section className="tx-empty">
    <span className="tx-badge tx-badge-expired">403 Forbidden</span>
    <h1>Access denied</h1>
    <p>This page requires the {role.toUpperCase()} role.</p>
    <Link className="tx-btn" to="/">Explore events</Link>
  </section></div>
  return <Outlet />
}
