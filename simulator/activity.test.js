import assert from 'node:assert/strict'
import { test } from 'node:test'
import { activity } from './activity.js'

const at = (text) => Date.parse(text)

test('the same seed gives the same events, and another seed does not', () => {
  const run = (seed) => [...activity(seed, at('2027-01-04'), at('2027-01-06'))]
  assert.deepEqual(run('a'), run('a'))
  assert.notDeepEqual(run('a')[0], run('b')[0])
})

test('overlapping runs repeat the same events instead of inventing new ones', () => {
  const ids = (from, to) => [...activity('a', at(from), at(to))].map((e) => e.event_id)
  const whole = ids('2027-01-04', '2027-01-06')
  const parts = new Set([...ids('2027-01-04', '2027-01-05T15:00Z'), ...ids('2027-01-05T14:00Z', '2027-01-06')])
  assert.equal(new Set(whole).size, whole.length)
  assert.deepEqual([...parts].sort(), whole.sort())
})

test('13 months stay under 2 million events, and there are always declining accounts', () => {
  const start = at('2026-07-01')
  const days = 600
  let total = 0
  const counts = []
  const active = new Map() // account -> day -> users
  for (const e of activity('fieldnote', start, start + days * 86_400_000)) {
    const day = Math.floor((at(e.occurred_at) - start) / 86_400_000)
    if (day >= days - 395) total++
    if (!active.has(e.account_id)) active.set(e.account_id, Array.from({ length: days }, () => new Set()))
    active.get(e.account_id)[day].add(e.user_id)
  }
  assert.ok(total < 2_000_000, `${total} events`)
  const users = (byDay, from) => new Set(byDay.slice(from, from + 28).flatMap((s) => [...s])).size
  // Before December most accounts had not joined, and the demo opened later.
  for (let day = 153; day <= days; day++) {
    const declining = [...active.values()].filter((byDay) => {
      const previous = users(byDay, day - 56)
      return previous >= 3 && (previous - users(byDay, day - 28)) * 10 >= previous * 3
    }).length
    counts.push(declining)
    assert.ok(declining >= 2 && declining <= 12, `${declining} declining accounts on day ${day}`)
  }
  console.log(`${total} events in the last 395 days, ${Math.min(...counts)} to ${Math.max(...counts)} declining accounts`)
})
