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
  if (before === 0) return now === 0 ? '0%' : 'New'
  const percent = Math.round(((now - before) / before) * 100)
  return percent === 0 ? '0%' : percent < 0 ? `−${-percent}%` : `+${number.format(percent)}%`
}

export function ago(instant: string, today: string): string {
  const days = Math.round((Date.parse(today) - Date.parse(instant.slice(0, 10))) / 86_400_000)
  return days <= 0 ? 'Today' : days === 1 ? 'Yesterday' : `${days} days ago`
}
