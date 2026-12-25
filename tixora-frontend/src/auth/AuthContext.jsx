import { createContext, useContext, useEffect, useState } from 'react'
import { keycloak, rememberSession, startAuth } from './keycloak'

const AuthContext = createContext(null)

function readSession() {
  return {
    authenticated: Boolean(keycloak.authenticated),
    user: keycloak.hasRealmRole('USER'),
    admin: keycloak.hasRealmRole('ADMIN'),
  }
}

export function AuthProvider({ children, initializationFailed }) {
  const [session, setSession] = useState(readSession)
  const [error, setError] = useState(initializationFailed ? 'Sign-in could not be completed.' : '')

  useEffect(() => {
    function syncSession() {
      rememberSession(keycloak.authenticated)
      setSession(readSession())
    }
    keycloak.onAuthLogout = syncSession
    keycloak.onAuthRefreshSuccess = syncSession
    return () => {
      keycloak.onAuthLogout = undefined
      keycloak.onAuthRefreshSuccess = undefined
    }
  }, [])

  async function authenticate(action, path) {
    setError('')
    try {
      if (action === 'logout') {
        rememberSession(false)
        await keycloak.logout({ redirectUri: window.location.origin + '/' })
      } else {
        await startAuth(action, path)
      }
    } catch {
      setError('Could not start the Keycloak request. Reload the page and try again.')
    }
  }

  return <AuthContext.Provider value={{ ...session, error, authenticate }}>
    {children}
  </AuthContext.Provider>
}

export const useAuth = () => useContext(AuthContext)
