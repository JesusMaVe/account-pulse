// The URL holds every filter, so any view can be shared or reloaded.
const current = $state({ url: new URL(location.href) })
let list = '/'
visit()

function visit() {
  current.url = new URL(location.href)
  if (location.pathname === '/') list = `/${location.search}`
}

export const route = {
  get path() {
    return current.url.pathname
  },
  /** The list of accounts as it was last seen, with its search and order. */
  get list() {
    return list
  },
  params(name: string) {
    return current.url.searchParams.getAll(name)
  },
  param(name: string) {
    return current.url.searchParams.get(name) ?? ''
  },
}

export function go(href: string, { replace = false } = {}) {
  const url = new URL(href, location.href)
  // Links inside the app do not say which workspace they are for: it stays the same.
  const workspace = route.param('workspace')
  if (workspace && !url.searchParams.has('workspace')) url.searchParams.set('workspace', workspace)
  history[replace ? 'replaceState' : 'pushState'](null, '', url)
  visit()
}

/** Follows links inside the app without reloading the page. */
export function followLinks(event: MouseEvent) {
  const link = (event.target as Element).closest('a')
  if (!link || link.origin !== location.origin || event.defaultPrevented || event.button !== 0
    || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return
  event.preventDefault()
  go(link.href)
  scrollTo(0, 0)
}

addEventListener('popstate', visit)

/** Changes some parameters of the current page. Empty ones disappear. */
export function setParams(changes: Record<string, string | string[]>) {
  const params = new URLSearchParams(location.search)
  for (const [name, value] of Object.entries(changes)) {
    params.delete(name)
    for (const one of [value].flat()) if (one || Array.isArray(value)) params.append(name, one)
  }
  go(`${location.pathname}${params.size ? `?${params}` : ''}`, { replace: true })
}
