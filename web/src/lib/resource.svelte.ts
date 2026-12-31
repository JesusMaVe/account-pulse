import { untrack } from 'svelte'


/**
 * Loads data again whenever what `load` reads changes. The previous data stays available meanwhile, so changing a
 * filter does not empty the page.
 */
export function resource<T>(load: () => Promise<T>) {
  let state = $state.raw<{ data?: T; error?: unknown; pending: boolean }>({ pending: true })
  const lastData = () => untrack(() => state.data)
  $effect(() => {
    let current = true
    const request = load()
    state = { data: lastData(), pending: true }
    request.then(
      (data) => current && (state = { data, pending: false }),
      (error) => current && (state = { error, pending: false }),
    )
    return () => (current = false)
  })
  return {
    get data() { return state.data },
    get error() { return state.error },
    get pending() { return state.pending },
  }
}
