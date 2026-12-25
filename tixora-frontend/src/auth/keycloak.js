import Keycloak from 'keycloak-js'

export const keycloak = new Keycloak({
  url: import.meta.env.VITE_KEYCLOAK_URL || 'http://localhost:8081',
  realm: 'tixora',
  clientId: 'tixora-web',
})

const callbackPath = '/auth/callback'
const redirectUri = new URL(callbackPath, window.location.origin).href
const returnPathKey = 'tixora.returnPath'
const sessionHintKey = 'tixora.sessionHint'

export async function initializeAuth() {
  // Only a session hint is persisted. Keycloak obtains fresh tokens after a reload.
  const restoreSession = window.location.pathname !== callbackPath
    && sessionStorage.getItem(sessionHintKey) === '1'
  const authenticated = await keycloak.init({
    pkceMethod: 'S256',
    flow: 'standard',
    redirectUri,
    checkLoginIframe: false,
  })
  rememberSession(authenticated)
  if (restoreSession && !authenticated) {
    const { pathname, search, hash } = window.location
    sessionStorage.setItem(returnPathKey, pathname + search + hash)
    await keycloak.login({ redirectUri, prompt: 'none' })
  }
}

export function rememberSession(authenticated) {
  if (authenticated) sessionStorage.setItem(sessionHintKey, '1')
  else sessionStorage.removeItem(sessionHintKey)
}

export function startAuth(action, returnPath) {
  sessionStorage.setItem(returnPathKey, returnPath)
  return keycloak[action]({ redirectUri })
}

export function takeReturnPath() {
  const path = sessionStorage.getItem(returnPathKey)
  sessionStorage.removeItem(returnPathKey)
  if (!path || !path.startsWith('/')) return '/'
  const target = new URL(path, window.location.origin)
  if (target.origin !== window.location.origin || target.pathname === callbackPath) return '/'
  return target.pathname + target.search + target.hash
}
