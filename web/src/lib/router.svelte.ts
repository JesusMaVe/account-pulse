// The URL holds every filter, so any view can be shared or reloaded.
const current = $state({ url: new URL(location.href) })

export const route = {
  get path() {
    return current.url.pathname
  },
  param(name: string) {
    return current.url.searchParams.get(name) ?? ''
  },
}

export function go(href: string, { replace = false } = {}) {
  history[replace ? 'replaceState' : 'pushState'](null, '', href)
  current.url = new URL(location.href)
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

addEventListener('popstate', () => (current.url = new URL(location.href)))
