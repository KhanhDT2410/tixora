import { Link, NavLink, Outlet, useLocation } from 'react-router-dom'
import { useAuth } from '../auth/AuthContext'

export function Layout() {
  const auth = useAuth()
  const { pathname, search, hash } = useLocation()
  const here = pathname + search + hash

  return <>
    <a className="skip" href="#main">Skip to content</a>
    <header className="site-header">
      <div className="container navbar">
        <Link className="brand" to="/" aria-label="Tixora home"><span aria-hidden="true">✦</span>Tixora</Link>
        <nav aria-label="Main navigation">
          <NavLink end to="/">Explore events</NavLink>
          {auth.user && <NavLink to="/my-reservations">My reservations</NavLink>}
          {auth.user && <NavLink to="/my-tickets">My tickets</NavLink>}
          {auth.admin && <NavLink to="/admin/events">Manage events</NavLink>}
        </nav>
        <div className="auth-actions">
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
      {auth.error && <p className="notice error" role="alert">{auth.error}</p>}
      <Outlet />
    </main>
    <footer className="site-footer"><div className="container">Tixora</div></footer>
  </>
}

export function RequireRole({ role }) {
  const auth = useAuth()
  const { pathname, search } = useLocation()
  if (!auth.authenticated) return <section className="panel">
    <h1>Sign in to continue</h1>
    <p>Sign in with your Tixora account to access this page.</p>
    <button onClick={() => auth.authenticate('login', pathname + search)}>Sign in</button>
  </section>
  if (!auth[role]) return <section className="panel">
    <h1>Access denied</h1>
    <p>This page requires the {role.toUpperCase()} role.</p>
    <Link to="/">Explore events</Link>
  </section>
  return <Outlet />
}
