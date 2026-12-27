export function EventPoster({ event }) {
  const variant = Number(BigInt(event.id) % 3n)
  return <div className={'sf-poster sf-poster-' + variant} aria-hidden="true">
    <strong>{event.name}</strong>
  </div>
}
