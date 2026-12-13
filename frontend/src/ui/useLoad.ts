// Loading a screen's data: `load` runs when the screen is shown and again when one of `deps` changes, and a failure
// becomes `error`, the message a screen shows. `load` stores what it read itself (a screen often reads several
// things). `reload` runs it again, after a change or from a Refresh button; it never rejects, since a failure shows as
// `error` too. A load that fails after the screen moved on to other deps, or went away, shows nothing.
//
// `change` runs one change the screen makes, such as a send: it clears `error`, reloads once the change went
// through, and shows a refusal as `error`. It never rejects, unless `rethrow` asks for the refusal to be passed on
// too, for a form that keeps what was typed when the change is refused.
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
