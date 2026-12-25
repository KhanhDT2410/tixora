export function Pagination({ page, size, itemCount = 0, hasNext = false, onNavigate, label = 'Items' }) {
  function changeSize(event) {
    onNavigate(0, Number(event.target.value))
  }

  return <nav className="pagination" aria-label={label}>
    <button className="secondary" disabled={page === 0} onClick={() => onNavigate(page - 1, size)}>
      Previous
    </button>
    <span>Page {page + 1}</span>
    <span className="pagination-count">{itemCount} on this page</span>
    <label className="pagination-size">
      Per page
      <select value={size} onChange={changeSize}>
        {[5, 10, 20, 50].map((option) => <option key={option} value={option}>{option}</option>)}
      </select>
    </label>
    <button className="secondary" disabled={!hasNext} onClick={() => onNavigate(page + 1, size)}>
      Next
    </button>
  </nav>
}
