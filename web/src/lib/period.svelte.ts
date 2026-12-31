import { addDays } from './format'
import { route } from './router.svelte'

export const MAX_DAYS = 400
const valid = (day: string) => /^\d{4}-\d{2}-\d{2}$/.test(day) && !Number.isNaN(Date.parse(day))

/** The range of days in the URL, or else the latest 90 complete ones. */
export function periodUntil(today: () => string) {
  const yesterday = $derived(addDays(today(), -1))
  const to = $derived(valid(route.param('to')) ? route.param('to') : yesterday)
  const from = $derived(valid(route.param('from')) ? route.param('from') : addDays(to, -89))
  const problem = $derived(from > to ? 'The first day must come before the last one.'
    : addDays(from, MAX_DAYS - 1) < to ? `Choose a range of ${MAX_DAYS} days or less.` : '')
  return {
    get yesterday() { return yesterday },
    get from() { return from },
    get to() { return to },
    get problem() { return problem },
  }
}
