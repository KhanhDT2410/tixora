import { request } from './client'

const protectedRequest = (path, options) => request(path, { ...options, authenticated: true })
const pathId = (id) => encodeURIComponent(id)

export const listEvents = (q, page, size, signal) =>
  request('/events?' + new URLSearchParams({ q, page, size }), { signal })
export const listAdminEvents = (q, page, size, signal) =>
  protectedRequest('/admin/events?' + new URLSearchParams({ q, page, size }), { signal })
export const getEvent = (id, signal) => request('/events/' + pathId(id), { signal })
export const reserve = (body) => protectedRequest('/reservations', { method: 'POST', body })
export async function getReservation(id, signal) {
  const { data, receivedAt, roundTrip } = await protectedRequest('/reservations/' + pathId(id), { signal, timing: true })
  return { reservation: data, receivedAt, roundTrip }
}
export const confirmPayment = (id) =>
  protectedRequest('/reservations/' + pathId(id) + '/confirm-payment', { method: 'POST' })
export const cancelReservation = (id) =>
  protectedRequest('/reservations/' + pathId(id) + '/cancel', { method: 'POST' })
export const getReservations = (page, size, signal) =>
  protectedRequest('/me/reservations?' + new URLSearchParams({ page, size }), { signal, timing: true })
export const getTickets = (page, size, signal) =>
  protectedRequest('/me/tickets?' + new URLSearchParams({ page, size }), { signal })
export const getAdminEvent = (id, signal) => protectedRequest('/admin/events/' + pathId(id), { signal })
export const getInventory = (id, signal) =>
  protectedRequest('/admin/events/' + pathId(id) + '/inventory', { signal })
export const saveEvent = (id, body, version) => id
  ? protectedRequest('/admin/events/' + pathId(id) + '?version=' + version, { method: 'PUT', body })
  : protectedRequest('/admin/events', { method: 'POST', body })
