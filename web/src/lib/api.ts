import { get, session } from './session.svelte'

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

/** conversion is the part of the first step that got here. */
export type Step = { event: string; count: number; conversion: number; droppedOff: number }
/** The first of `weeks` is the one that starts on `monday`. The last one of every cohort has not ended. */
export type Cohort = { monday: string; accounts: number; weeks: { accounts: number; ended: boolean }[] }

const overviews = new Map<string, Promise<Overview>>()

export const api = {
  overview: () => {
    const { workspace } = session
    let overview = overviews.get(workspace)
    if (!overview) {
      overview = get<Overview>('overview', {}).catch((error) => {
        overviews.delete(workspace) // Allow another try
        throw error
      })
      overviews.set(workspace, overview)
    }
    return overview
  },
  accounts: ({ declining, search, sort, page }: { declining: boolean; search: string; sort: string; page: number }) =>
    get<AccountPage>('accounts', { declining: String(declining), search, sort, page: String(page) }),
  account: (id: string) => get<AccountDetails>('account', { id }),
  funnel: ({ steps, ...params }: { steps: string[]; from: string; to: string; window: string; by: string }) =>
    get<Step[]>('funnel', params, steps.map((step) => ['step', step])),
  retention: (weeks: string) => get<Cohort[]>('retention', { weeks }),
  trends: (params: { from: string; to: string; event: string; account: string }) => get<Day[]>('trends', params),
}
