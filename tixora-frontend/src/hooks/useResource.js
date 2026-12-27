import { useCallback, useEffect, useState } from 'react'

export function useResource(load, { keepDataOnRefresh = false } = {}) {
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

  if (result?.load !== load || (result.version !== version && !(keepDataOnRefresh && result.data))) return { loading: true, reload }
  return { ...result, reload }
}
