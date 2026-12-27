import { useRef, useState } from 'react'

export function useSubmission() {
  const active = useRef(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState(null)

  async function submit(operation) {
    if (active.current) return
    active.current = true
    setBusy(true)
    setError(null)
    try {
      await operation()
    } catch (failure) {
      setError(failure)
    } finally {
      active.current = false
      setBusy(false)
    }
  }

  return { busy, error, submit, clearError: () => setError(null) }
}
