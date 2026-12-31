import { render, screen, waitFor, within } from '@testing-library/svelte'
import userEvent from '@testing-library/user-event'
import { createAgent } from '@ui-sdk/svelte/agent'
import { beforeEach, expect, test, vi } from 'vitest'
import App from '../App.svelte'
import { go } from '../lib/router.svelte'

const periods = { previousFrom: '2027-04-20', previousTo: '2027-05-17', currentFrom: '2027-05-18', currentTo: '2027-06-14' }
const account = (id: string, before: number, now: number) => ({
  id, name: `${id} Inc`, activeUsers: now, previousActiveUsers: before, declining: now <= before * 0.7, lastActiveAt: '2027-06-14T10:00:00Z',
})
const day = (day: string) => ({ day, events: 5, activeUsers: 2 })
const responses: Record<string, (params: URLSearchParams) => unknown> = {
  overview: () => ({
    workspace: 'Demo', today: '2027-06-15', periods, events: ['login', 'report.exported'],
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
  trends: () => [day('2027-06-13'), day('2027-06-14')],
}
const requests: URL[] = []
const agent = createAgent()

beforeEach(() => {
  requests.length = 0
  vi.stubGlobal('fetch', async (path: string) => {
    const url = new URL(path, location.origin)
    requests.push(url)
    return Response.json(responses[url.pathname.replace('/api/', '')](url.searchParams))
  })
})

const open = (href: string) => {
  go(href)
  render(App)
}
const lastTrends = () => Object.fromEntries(requests.filter((url) => url.pathname === '/api/trends').at(-1)!.searchParams)

test('lists declining accounts, then all of them page by page, and keeps it in the URL', async () => {
  open('/')
  await screen.findByRole('heading', { name: '1 account is losing end users' })
  expect(screen.getByRole('link', { name: 'acme Inc' }).getAttribute('href')).toBe('/account?id=acme')

  await userEvent.click(screen.getByRole('radio', { name: 'All accounts' }))
  await screen.findByRole('heading', { name: '36 accounts' })
  expect(location.search).toBe('?show=all')

  await userEvent.click(within(screen.getByRole('navigation', { name: 'Pages of accounts' })).getByRole('link', { name: 'Next page' }))
  await screen.findByRole('link', { name: 'zephyr Inc' })
  expect(location.search).toBe('?show=all&page=2')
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
  expect(screen.getByRole('radio', { name: '90 days' })).toHaveProperty('ariaChecked', 'true')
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

  const first = screen.getByRole('textbox', { name: 'First day (UTC)' })
  await userEvent.clear(first)
  await userEvent.type(first, '6/1/2027{Enter}')
  await waitFor(() => expect(lastTrends().from).toBe('2027-06-01'))
  expect(location.search).toBe('?event=login&account=borealis&from=2027-06-01&to=2027-06-14')
  expect(screen.queryByRole('radio', { checked: true })).toBeNull()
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
  await userEvent.click(screen.getByRole('radio', { name: '28 days' }))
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
      { ref: 'Latest days', action: 'setValue', args: ['28 days'] },
    ],
  })
  expect(result.ok, result.error?.message).toBe(true)
  await waitFor(() => expect(lastTrends()).toMatchObject({ event: 'report.exported', from: '2027-05-18', to: '2027-06-14' }))
})
