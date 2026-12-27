import { keycloak } from '../auth/keycloak'

const base = import.meta.env.VITE_API_URL || 'http://localhost:8080/api/v1'
const statusMessages = {
  400: 'Check the submitted values.',
  401: 'Your session has ended. Sign in again to continue.',
  403: 'Your account does not have access to this action.',
  404: 'The requested resource could not be found.',
  409: 'The current state prevents this action.',
  503: 'The service is busy. Wait a moment and try again.',
}

export class ApiError extends Error {
  constructor(status, body) {
    super((status === 401 ? statusMessages[401] : body?.message)
      || statusMessages[status] || 'The request could not be completed.')
    this.status = status
    this.code = body?.code
    this.retryable = body?.retryable === true
    this.fieldErrors = body?.fieldErrors || []
  }
}

export async function request(path, { authenticated = false, body, method = 'GET', signal, timing = false } = {}) {
  const headers = { Accept: 'application/json' }
  if (authenticated) {
    if (!keycloak.authenticated) throw new ApiError(401)
    try {
      await keycloak.updateToken(30)
    } catch {
      // A transient connection failure can leave a usable refresh token in memory.
      if (keycloak.authenticated) {
        throw new Error('Could not refresh your session. Check your connection and try again.')
      }
      throw new ApiError(401)
    }
    if (!keycloak.token) throw new ApiError(401)
    headers.Authorization = 'Bearer ' + keycloak.token
  }
  if (body !== undefined) headers['Content-Type'] = 'application/json'
  const sentAt = performance.now()
  let response
  try {
    response = await fetch(base + path, {
      method, headers, signal, body: body === undefined ? undefined : JSON.stringify(body),
    })
  } catch (error) {
    if (error.name === 'AbortError') throw error
    throw new ApiError(0, { message: 'Could not reach Tixora. Check your connection.' })
  }
  const result = await response.json().catch((error) => {
    if (error.name === 'AbortError') throw error
    return null
  })
  if (!response.ok) {
    if (authenticated && response.status === 401 && headers.Authorization === 'Bearer ' + keycloak.token) {
      keycloak.clearToken()
    }
    throw new ApiError(response.status, result)
  }
  if (result === null) throw new ApiError(0, { message: 'Tixora returned an unreadable response.' })
  const serverTime = Date.parse(response.headers.get('X-Server-Time'))
  if (!timing && Number.isFinite(serverTime)) {
    const received = performance.now()
    return { ...result, serverNow: () => serverTime + (performance.now() - received) }
  }
  if (!timing) return result
  const receivedAt = performance.now()
  return { data: result, receivedAt, roundTrip: receivedAt - sentAt }
}
