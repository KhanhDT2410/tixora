export function Feedback({ resource, children }) {
  if (resource.loading) return <p className="notice" role="status">Loading…</p>
  if (resource.error) return <div className="panel">
    <ErrorMessage error={resource.error} />
    <button className="secondary" onClick={resource.reload}>Try again</button>
  </div>
  return children(resource.data)
}

export function ErrorMessage({ error }) {
  if (!error) return null
  return <div className="notice error" role="alert">
    <p>{error.message}</p>
    {error.retryable && <p>Wait a moment before trying again.</p>}
    {error.fieldErrors?.length > 0 && <ul>
      {error.fieldErrors.map(({ field, message }, index) =>
        <li key={field + index}>{field}: {message}</li>)}
    </ul>}
  </div>
}

export function Inventory({ inventory }) {
  return <dl className="inventory">
    <div><dt>Total capacity</dt><dd>{inventory.totalCapacity}</dd></div>
    <div><dt>Sold</dt><dd>{inventory.soldQuantity}</dd></div>
    <div><dt>Held</dt><dd>{inventory.heldQuantity}</dd></div>
    <div><dt>Remaining</dt><dd>{inventory.remainingQuantity}</dd></div>
  </dl>
}
