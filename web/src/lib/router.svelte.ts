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
  param(name: string) {
    return current.url.searchParams.get(name) ?? ''
  },
}

export function go(href: string, { replace = false } = {}) {
  history[replace ? 'replaceState' : 'pushState'](null, '', href)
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
