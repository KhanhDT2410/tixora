import { useCallback, useEffect, useState } from 'react'

export function useResource(load) {
  const [version, setVersion] = useState(0)
  const [result, setResult] = useState(null)
  const reload = useCallback(() => setVersion((current) => current + 1), [])

  useEffect(() => {
    const controller = new AbortController()
    load(controller.signal).then(
      (data) => {
        if (!controller.signal.aborted) setResult({ load, version, data })
      },
      (error) => {
        if (!controller.signal.aborted) setResult({ load, version, error })
      },
    )
    return () => controller.abort()
  }, [load, version])

  if (result?.load !== load || result.version !== version) return { loading: true, reload }
  return { ...result, reload }
}
