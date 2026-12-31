const number = new Intl.NumberFormat('en-US')
const short = new Intl.DateTimeFormat('en-US', { month: 'short', day: 'numeric', timeZone: 'UTC' })
const long = new Intl.DateTimeFormat('en-US', { month: 'short', day: 'numeric', year: 'numeric', timeZone: 'UTC' })

export const formatNumber = (n: number) => number.format(n)
/** Days are UTC (docs/adr/0003), whatever the browser's time zone. */
export const formatDay = (day: string) => short.format(new Date(day))
export const formatDate = (day: string) => long.format(new Date(day))
export const plural = (n: number, word: string) => `${number.format(n)} ${word}${n === 1 ? '' : 's'}`

export function addDays(day: string, days: number): string {
  const date = new Date(`${day}T00:00:00Z`)
  date.setUTCDate(date.getUTCDate() + days)
  return date.toISOString().slice(0, 10)
}

export function change(now: number, before: number): string {
  if (before === 0) return now === 0 ? 'No change' : 'New activity'
  const percent = Math.round(((now - before) / before) * 100)
  return percent === 0 ? 'No change' : percent < 0 ? `Down ${-percent}%` : `Up ${percent}%`
}
