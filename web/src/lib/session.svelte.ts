import { HttpError, request } from './http'
import { route } from './router.svelte'

export type Workspace = { slug: string; name: string }
/** The email is null for someone who has not signed in. */
export type Session = { email: string | null; demo: boolean; workspaces: Workspace[]; csrfToken: string }

let current = $state.raw<Session>()
let error = $state.raw<unknown>()
/**
 * The one in the URL, which can be one that this member cannot see, or else the first. Derived, so that changing a
 * filter in the URL does not load the workspace again.
 */
const workspace = $derived(route.param('workspace') || (current?.workspaces[0]?.slug ?? ''))

async function load() {
  try {
    current = await request<Session>('session')
    error = undefined
  } catch (cause) {
    error = cause
  }
}

/** Asks for the CSRF token each time, because signing in or out in another tab replaces it. */
async function post(path: string, body?: unknown) {
  const { csrfToken } = await request<Session>('session')
  await request(path, {
    method: 'POST',
    headers: { 'X-XSRF-TOKEN': csrfToken, 'Content-Type': 'application/json' },
    body: JSON.stringify(body ?? {}),
  })
  await load()
}

export const session = {
  get current() { return current },
  get error() { return error },
  get workspace() { return workspace },
  load,
  signIn: (email: string, password: string) => post('login', { email, password }),
  openDemo: () => post('demo'),
  signOut: () => post('logout'),
}

/** Loads something of the current workspace. If the session is over, App shows the sign in screen. */
export async function get<T>(path: string, params: Record<string, string>, repeated: string[][] = []): Promise<T> {
  try {
    return await request<T>(`${path}?${new URLSearchParams([...Object.entries({ workspace: session.workspace, ...params }), ...repeated])}`)
  } catch (cause) {
    if (cause instanceof HttpError && cause.status === 401) await load()
    throw cause
  }
}
