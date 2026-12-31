import { render, screen, waitFor, within } from '@testing-library/svelte'
import userEvent from '@testing-library/user-event'
import { createAgent } from '@ui-sdk/svelte/agent'
import { beforeEach, expect, test, vi } from 'vitest'
import App from '../App.svelte'
import { go } from '../lib/router.svelte'

const periods = { previousFrom: '2027-04-20', previousTo: '2027-05-17', currentFrom: '2027-05-18', currentTo: '2027-06-14' }
const account = (id: string, before: number, now: number) => ({
  id, name: `${id} Inc`, activeUsers: now, previousActiveUsers: before, declining: now <= before * 0.7, lastActiveAt: '2027-06-14T10:00:00Z', weeks: [4, 4, 4, 4, 2, 2, 2, 2],
})
const day = (day: string) => ({ day, events: 5, activeUsers: 2 })
const responses: Record<string, (params: URLSearchParams) => unknown> = {
  overview: () => ({
    workspace: 'Demo', today: '2027-06-15', periods,
    summary: { activeUsers: 11, previousActiveUsers: 20, events: 14, previousEvents: 21, accounts: 36, declining: 1 },
    events: ['login', 'report.exported'],
    accounts: [{ id: 'acme', name: 'Acme Inc' }, { id: 'borealis', name: 'Borealis Inc' }],
  }),
  accounts: (params) => params.get('declining') === 'true'
    ? { accounts: [account('acme', 4, 2)], total: 1, page: 1, size: 20 }
    : { accounts: [account(params.get('page') === '2' ? 'zephyr' : 'acme', 4, 2)], total: 36, page: Number(params.get('page')), size: 20 },
  account: () => ({
    account: account('acme', 4, 2), firstActiveAt: '2027-04-01T00:00:00Z', periods, days: [day('2027-05-17'), day('2027-05-18')],
    features: [{ name: 'login', status: 'dropped', events: 0, previousEvents: 3, users: 0, firstUsedAt: '2027-04-01T00:00:00Z' }],
    users: [{ id: 'u1', events: 3, lastActiveDay: '2027-06-14' }],
  }),
  funnel: (params) => params.getAll('step').map((event, i) => ({ event, count: 40 - 10 * i, conversion: 1 - i / 4, droppedOff: i && 10 })),
  retention: () => [
    { monday: '2027-05-31', accounts: 4, weeks: [{ accounts: 4, ended: true }, { accounts: 3, ended: true }, { accounts: 1, ended: false }] },
    { monday: '2027-06-07', accounts: 0, weeks: [{ accounts: 0, ended: true }, { accounts: 0, ended: false }] },
    { monday: '2027-06-14', accounts: 2, weeks: [{ accounts: 2, ended: false }] },
  ],
  trends: () => [day('2027-06-13'), day('2027-06-14')],
}
let me = { email: 'demo@example.com' as string | null, demo: true, csrfToken: 'token', workspaces: [{ slug: 'demo', name: 'Demo' }] }
const requests: URL[] = []
const agent = createAgent()

beforeEach(() => {
  history.replaceState(null, '', '/')
  dispatchEvent(new PopStateEvent('popstate'))
  requests.length = 0
  me = { email: 'demo@example.com', demo: true, csrfToken: 'token', workspaces: [{ slug: 'demo', name: 'Demo' }] }
  vi.stubGlobal('fetch', async (path: string, init?: RequestInit) => {
    const url = new URL(path, location.origin)
    requests.push(url)
    if (init?.method === 'POST') {
      expect(new Headers(init.headers).get('X-XSRF-TOKEN')).toBe('token')
      if (url.pathname === '/api/login' && JSON.parse(String(init.body)).password !== 'secret') return new Response(null, { status: 401 })
      me = { ...me, email: url.pathname === '/api/logout' ? null : 'demo@example.com' }
      return new Response(null, { status: 204 })
    }
    if (url.pathname === '/api/session') return Response.json(me)
    if (!me.email) return new Response(null, { status: 401 })
    return Response.json(responses[url.pathname.replace('/api/', '')](url.searchParams))
  })
})

const open = (href: string) => {
  go(href)
  render(App)
}
/** Without the workspace, which every request has. */
function last(path: string) {
  const { workspace, ...params } = Object.fromEntries(requests.filter((url) => url.pathname === path).at(-1)!.searchParams)
  expect(workspace).toBeTruthy()
  return params
}
const lastTrends = () => last('/api/trends')
const lastAccounts = () => last('/api/accounts')

test('sums up the workspace and lists the accounts that fell the most first', async () => {
  open('/')
  await screen.findByRole('heading', { name: 'Accounts' })
  expect((await screen.findByText('Active end users')).parentElement!.textContent).toMatch(/11\s*−45% from 20/)
  expect(lastAccounts()).toEqual({ declining: 'false', search: '', sort: 'change', page: '1' })
  const row = screen.getByRole('row', { name: /acme Inc/ })
  expect(row.textContent).toMatch(/4\s*2\s*−50%\s*Yesterday/)
  expect(within(row).getByRole('link').getAttribute('href')).toBe('/account?id=acme')
})

test('sorts, filters and turns pages, and keeps it in the URL', async () => {
  open('/')
  await userEvent.click(await screen.findByRole('button', { name: 'Users now' }))
  await waitFor(() => expect(lastAccounts().sort).toBe('-users'))
  expect(screen.getByRole('columnheader', { name: 'Users now' }).getAttribute('aria-sort')).toBe('descending')
  await userEvent.click(screen.getByRole('button', { name: 'Users now' }))
  await waitFor(() => expect(lastAccounts().sort).toBe('users'))

  await userEvent.click(within(screen.getByRole('navigation', { name: 'Pages of accounts' })).getByRole('link', { name: 'Next page' }))
  await screen.findByRole('link', { name: 'zephyr Inc' })
  expect(location.search).toBe('?sort=users&page=2')

  await userEvent.click(screen.getByRole('radio', { name: 'Declining' }))
  await waitFor(() => expect(lastAccounts()).toMatchObject({ declining: 'true', page: '1' }))
  expect(location.search).toBe('?show=declining&sort=users')
})

test('searches while typing, and an account leads back to the same list', async () => {
  open('/')
  await userEvent.type(await screen.findByRole('textbox', { name: 'Search accounts' }), 'acm')
  await waitFor(() => expect(lastAccounts().search).toBe('acm'))
  expect(requests.filter((url) => url.searchParams.get('search')).length).toBe(1)
  await userEvent.click(screen.getByRole('link', { name: 'acme Inc' }))
  expect((await screen.findByRole('link', { name: 'Back to accounts' })).getAttribute('href')).toBe('/?q=acm')
})

test('remembers the theme', async () => {
  open('/')
  await userEvent.click(screen.getByRole('button', { name: 'Use the dark theme' }))
  expect([document.documentElement.dataset.theme, localStorage.getItem('theme')]).toEqual(['dark', 'dark'])
  await userEvent.click(screen.getByRole('button', { name: 'Use the light theme' }))
  expect([document.documentElement.dataset.theme, localStorage.getItem('theme')]).toEqual(['light', 'light'])
})

test('each chart of an account has its own table', async () => {
  open('/account?id=acme')
  await screen.findByRole('heading', { name: 'acme Inc' })
  await userEvent.click(screen.getByRole('button', { name: 'View as table: Events per day' }))
  const [table] = screen.getAllByRole('table')
  expect(within(table).getByText('May 17, 2027')).toBeTruthy()
})

test('trends start with the filters of the URL and default to the latest 90 complete days', async () => {
  open('/trends?account=borealis')
  await screen.findByRole('heading', { name: 'Events per day' })
  expect(lastTrends()).toEqual({ from: '2027-03-17', to: '2027-06-14', event: '', account: 'borealis' })
  expect(screen.getByRole<HTMLInputElement>('combobox', { name: 'Account' }).value).toBe('Borealis Inc')
  expect(screen.getByRole('combobox', { name: 'Period' }).textContent).toContain('Last 90 days')
  expect(screen.queryByRole('textbox', { name: 'First day (UTC)' })).toBeNull()
})

test('every filter can be used with the keyboard', async () => {
  open('/trends')
  await screen.findByRole('heading', { name: 'Events per day' })
  screen.getByRole('combobox', { name: 'Event' }).focus()
  await userEvent.keyboard('{Enter}{ArrowDown}{Enter}')
  await waitFor(() => expect(lastTrends().event).toBe('login'))

  const search = screen.getByRole('combobox', { name: 'Account' })
  await userEvent.clear(search)
  await userEvent.type(search, 'bor{ArrowDown}{Enter}')
  await waitFor(() => expect(lastTrends().account).toBe('borealis'))

  screen.getByRole('combobox', { name: 'Period' }).focus()
  await userEvent.keyboard('{Enter}{End}{Enter}')
  const first = await screen.findByRole('textbox', { name: 'First day (UTC)' })
  await userEvent.clear(first)
  await userEvent.type(first, '6/1/2027{Enter}')
  await waitFor(() => expect(lastTrends().from).toBe('2027-06-01'))
  expect(location.search).toBe('?event=login&account=borealis&from=2027-06-01&to=2027-06-14')
})

test('the filters show the previous charts until the new ones arrive', async () => {
  open('/trends')
  await screen.findByRole('heading', { name: 'Events per day' })
  let answer = () => {}
  const real = fetch
  vi.stubGlobal('fetch', async (path: string) => {
    await new Promise<void>((resolve) => (answer = resolve))
    return real(path)
  })
  screen.getByRole('combobox', { name: 'Period' }).focus()
  await userEvent.keyboard('{Enter}{Home}{Enter}')
  expect(screen.getByRole('heading', { name: 'Events per day' })).toBeTruthy()
  expect(document.querySelector('[aria-busy="true"]')).toBeTruthy()
  answer()
  await waitFor(() => expect(document.querySelector('[aria-busy="true"]')).toBeNull())
})

test('an agent can find and change every filter', async () => {
  open('/trends')
  await screen.findByRole('heading', { name: 'Events per day' })
  const components = agent.snapshot().filter((entry) => !entry.offPage && entry.component !== 'more' && entry.component !== 'closed')
  for (const entry of components) expect(entry.label, `${entry.component} ${entry.ref} has no name`).toBeTruthy()

  const result = await agent.act({
    steps: [
      { ref: 'Event', action: 'setValue', args: ['report.exported'] },
      { ref: 'Period', action: 'setValue', args: ['Last 28 days'] },
    ],
  })
  expect(result.ok, result.error?.message).toBe(true)
  await waitFor(() => expect(lastTrends()).toMatchObject({ event: 'report.exported', from: '2027-05-18', to: '2027-06-14' }))
})

test('asks to sign in, says what went wrong, and opens the page of the URL', async () => {
  me.email = null
  open('/trends')
  const form = within(await screen.findByRole('form', { name: 'Sign in' }))
  expect(screen.queryByRole('navigation')).toBeNull()
  await userEvent.type(form.getByLabelText('Email'), 'demo@example.com')
  await userEvent.type(form.getByLabelText('Password'), 'wrong{Enter}')
  await waitFor(() => expect(screen.getByRole('alert').textContent).toBe('The email or the password is wrong.'))
  await userEvent.clear(form.getByLabelText('Password'))
  await userEvent.type(form.getByLabelText('Password'), 'secret{Enter}')
  await screen.findByRole('heading', { name: 'Events per day' })
  await userEvent.click(screen.getByRole('button', { name: 'Sign out' }))
  await userEvent.click(await screen.findByRole('button', { name: 'Open the demo' }))
  await screen.findByRole('row', { name: /acme Inc/ })
})

test('an expired session leads to signing in again', async () => {
  open('/')
  await screen.findByRole('row', { name: /acme Inc/ })
  me.email = null
  await userEvent.click(screen.getByRole('radio', { name: 'Declining' }))
  await screen.findByRole('form', { name: 'Sign in' })
})

test('changes workspace, keeps it while browsing, and explains one that is not visible', async () => {
  me.workspaces.push({ slug: 'second', name: 'Second' })
  open('/')
  const picker = await screen.findByRole('combobox', { name: 'Workspace' })
  picker.focus()
  await userEvent.keyboard('{Enter}{ArrowDown}{Enter}')
  await waitFor(() => expect(requests.filter((url) => url.pathname === '/api/accounts').at(-1)!.searchParams.get('workspace')).toBe('second'))
  await userEvent.click(screen.getByRole('link', { name: 'Trends' }))
  await screen.findByRole('heading', { name: 'Events per day' })
  expect(location.search).toBe('?workspace=second')
  go('/?workspace=secret')
  await userEvent.click(await screen.findByRole('link', { name: 'Open Demo' }))
  await screen.findByRole('row', { name: /acme Inc/ })
})

test('builds a funnel with the keyboard: chooses, adds, orders and removes steps', async () => {
  open('/funnel?from=2027-06-01&to=2027-06-14')
  const choose = async (name: string, keys: string) => {
    ;(await screen.findByRole('combobox', { name })).focus()
    await userEvent.keyboard(keys)
  }
  const steps = () => requests.filter((url) => url.pathname === '/api/funnel').at(-1)?.searchParams.getAll('step')
  await choose('Step 1', '{Enter}{Home}{Enter}')
  await screen.findByText(/Choose an event for each step/)
  expect(steps()).toBeUndefined()
  await choose('Step 2', '{Enter}{End}{Enter}')
  await waitFor(() => expect(steps()).toEqual(['login', 'report.exported']))
  await screen.findByText('30 accounts, 10 fewer than the step before')
  expect(screen.getByText('75%')).toBeTruthy()

  screen.getByRole('button', { name: 'Move step 2 up' }).focus()
  await userEvent.keyboard('{Enter}')
  await waitFor(() => expect(steps()).toEqual(['report.exported', 'login']))
  await waitFor(() => expect(document.activeElement?.getAttribute('aria-label')).toBe('Move step 1 down'))

  await userEvent.click(screen.getByRole('button', { name: 'Add a step' }))
  await waitFor(() => expect(document.activeElement?.getAttribute('aria-label')).toBe('Step 3'))
  await choose('Step 3', '{Enter}{Home}{Enter}')
  await waitFor(() => expect(steps()).toEqual(['report.exported', 'login', 'login']))
  await userEvent.click(screen.getByRole('button', { name: 'Remove step 1' }))
  await waitFor(() => expect(steps()).toEqual(['login', 'login']))

  await userEvent.click(screen.getByRole('radio', { name: 'End users' }))
  await screen.findByText('30 end users, 10 fewer than the step before')
  expect(location.search).toBe('?from=2027-06-01&to=2027-06-14&step=login&step=login&by=user')
  expect(screen.getByRole('link', { name: 'Trends' }).getAttribute('href')).toBe('/trends?from=2027-06-01&to=2027-06-14')
})

test('retention gives every number as text and sets apart the week that has not ended', async () => {
  open('/retention')
  const table = within(await screen.findByRole('table', { name: 'Retention by week' }))
  const cells = (name: RegExp) => within(table.getByRole('row', { name })).getAllByRole('cell').map((cell) => cell.textContent!.trim())
  expect(cells(/^All/)).toEqual(['6', '75%', ''])
  expect(cells(/^May 31/)).toEqual(['4', '75%', '25% so far'])
  expect(cells(/^Jun 14/)).toEqual(['2', '', ''])
  expect(table.queryByRole('row', { name: /^Jun 7/ })).toBeNull()
})
