// Neither `reload` nor `change` rejects (unless `rethrow`, for a form that keeps what was typed): a failure shows
// as `error`. A load that fails after the screen moved on, or went away, shows nothing.
import { useCallback, useEffect, useState, type SetState } from './runtime.ts'

export interface ChangeOptions {
  rethrow?: boolean
}

export interface Loaded {
  error: string | null
  setError: SetState<string | null>
  reload(): Promise<void>
  change(action: () => Promise<unknown>, options?: ChangeOptions): Promise<void>
}

export function useLoad(load: () => Promise<unknown>, deps: readonly unknown[]): Loaded {
  const [error, setError] = useState<string | null>(null)
  const [current] = useState<{ deps: readonly unknown[] | null }>(() => ({ deps: null }))

  const reload = useCallback(() => {
    const loadingFor = current.deps
    return load().then(() => {}, (failure: Error) => {
      if (current.deps === loadingFor) setError(failure.message)
    })
  }, deps)

  useEffect(() => {
    current.deps = deps
    reload()
    return () => { current.deps = null }
  }, [reload])

  const change = (action: () => Promise<unknown>, options: ChangeOptions = {}) => {
    setError(null)
    return action().then(reload, (failure: Error) => {
      setError(failure.message)
      if (options.rethrow) throw failure
    })
  }

  return { error, setError, reload, change }
}
