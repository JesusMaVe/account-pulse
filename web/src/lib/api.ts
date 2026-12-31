export type Day = { day: string; events: number; activeUsers: number }
export type Periods = { previousFrom: string; previousTo: string; currentFrom: string; currentTo: string }
export type Account = {
  id: string
  name: string
  activeUsers: number
  previousActiveUsers: number
  declining: boolean
  lastActiveAt: string
}
export type ListedAccount = Account & { weeks: number[] }
export type Summary = {
  activeUsers: number
  previousActiveUsers: number
  events: number
  previousEvents: number
  accounts: number
  declining: number
}
export type Overview = {
  workspace: string
  today: string
  periods: Periods
  summary: Summary
  events: string[]
  accounts: { id: string; name: string }[]
}
export type AccountPage = { accounts: ListedAccount[]; total: number; page: number; size: number }
export type Feature = {
  name: string
  status: 'adopted' | 'used' | 'dropped' | 'unused'
  events: number
  previousEvents: number
  users: number
  firstUsedAt: string
}
export type AccountDetails = {
  account: Account
  firstActiveAt: string
  periods: Periods
  days: Day[]
  features: Feature[]
  users: { id: string; events: number; lastActiveDay: string }[]
}

export class HttpError extends Error {
  constructor(readonly status: number) {
    super(`HTTP ${status}`)
  }
}

async function get<T>(path: string, params: Record<string, string>): Promise<T> {
  const response = await fetch(`/api/${path}?${new URLSearchParams(params)}`)
  if (!response.ok) throw new HttpError(response.status)
  return response.json()
}

let overview: Promise<Overview> | undefined

export const api = {
  overview: () => (overview ??= get<Overview>('overview', {}).catch((error) => {
    overview = undefined // Allow another try
    throw error
  })),
  accounts: ({ declining, search, sort, page }: { declining: boolean; search: string; sort: string; page: number }) =>
    get<AccountPage>('accounts', { declining: String(declining), search, sort, page: String(page) }),
  account: (id: string) => get<AccountDetails>('account', { id }),
  trends: (params: { from: string; to: string; event: string; account: string }) => get<Day[]>('trends', params),
}
