const vietnamTime = new Intl.DateTimeFormat('en-GB', {
  timeZone: 'Asia/Ho_Chi_Minh', dateStyle: 'medium', timeStyle: 'short', hourCycle: 'h23',
})
const vietnamInputParts = new Intl.DateTimeFormat('en-GB', {
  timeZone: 'Asia/Ho_Chi_Minh', year: 'numeric', month: '2-digit', day: '2-digit',
  hour: '2-digit', minute: '2-digit', second: '2-digit', hourCycle: 'h23',
})
const currency = new Intl.NumberFormat('vi-VN', { style: 'currency', currency: 'VND' })

export const formatVnd = (value) => currency.format(BigInt(value))
export const formatDate = (value) => vietnamTime.format(new Date(value)) + ' ICT'

export function toVietnamInput(value) {
  const parts = Object.fromEntries(vietnamInputParts.formatToParts(new Date(value))
    .map(({ type, value }) => [type, value]))
  return parts.year.padStart(4, '0') + '-' + parts.month + '-' + parts.day + 'T'
    + parts.hour + ':' + parts.minute + ':' + parts.second
}

export function eventStart(value, original) {
  const normalized = value.length === 16 ? value + ':00' : value
  return original && normalized === toVietnamInput(original) ? original : fromVietnamInput(normalized)
}

export function fromVietnamInput(value) {
  const local = value.length === 16 ? value + ':00' : value
  const nominalUtc = Date.parse(local + 'Z')
  const localTimeAt = (instant) => Date.parse(toVietnamInput(instant) + 'Z')
  const candidate = nominalUtc - (localTimeAt(nominalUtc) - nominalUtc)
  const instant = candidate + nominalUtc - localTimeAt(candidate)
  if (localTimeAt(instant) !== nominalUtc) {
    throw new Error('This local time does not exist in Asia/Ho_Chi_Minh.')
  }
  return new Date(instant).toISOString()
}
