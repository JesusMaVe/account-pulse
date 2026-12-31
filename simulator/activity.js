// Generates the activity of a fictional B2B SaaS, "Fieldnote".
//
// Everything is a pure function of the seed and the date, event IDs included. Generating the same hour twice gives
// the same events, so runs can overlap and the server drops the duplicates.
import { createHash } from 'node:crypto'
import { readFileSync } from 'node:fs'

const DAY = 86_400_000
const EPOCH = Date.UTC(2026, 0, 1)
const FEATURES = ['note.created', 'dashboard.viewed', 'comment.added', 'report.exported', 'template.used',
  'member.invited', 'integration.connected']

export const accountNames = JSON.parse(readFileSync(new URL('./accounts.json', import.meta.url), 'utf8'))

const digest = (...parts) => createHash('sha256').update(parts.join('|')).digest()

/** Numbers in [0, 1) that depend only on the parts. */
function random(...parts) {
  let state = digest(...parts).readUInt32LE()
  return () => {
    state = (state + 0x6d2b79f5) | 0
    let t = Math.imul(state ^ (state >>> 15), 1 | state)
    t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296
  }
}

function uuid(...parts) {
  const bytes = digest(...parts).subarray(0, 16)
  bytes[6] = (bytes[6] & 0x0f) | 0x80 // version 8: custom
  bytes[8] = (bytes[8] & 0x3f) | 0x80
  return bytes.toString('hex').replace(/^(.{8})(.{4})(.{4})(.{4})(.{12})$/, '$1-$2-$3-$4-$5')
}

const position = (day, period, phase) => (((day + phase) % period) + period) % period / period

/** The share of an account's end users who are around on a day. Cycles keep the demo varied however long it runs. */
function presence({ kind, phase }, day) {
  if (kind === 'steady') return 0.9 + 0.1 * Math.sin((day + phase) / 20)
  if (kind === 'growing') return 0.25 + 0.75 * Math.min(1, position(day, 420, phase) * 1.3)
  // Churning: recovers slowly, holds, then loses most of its end users within two months.
  const p = position(day, 160, phase)
  if (p < 0.45) return 0.2 + 0.8 * (p / 0.45)
  if (p < 0.65) return 1
  return 1 - 0.8 * ((p - 0.65) / 0.35)
}

function buildAccounts(seed) {
  const ids = Object.keys(accountNames)
  return ids.map((id, index) => {
    const next = random(seed, id)
    const kind = ['churning', 'steady', 'churning', 'growing'][index % 4]
    const phase = Math.floor(next() * 420)
    const life = random(seed, id, 'life')
    // A third of the accounts were there from the start. The rest joined during the second half of 2026.
    const joined = index % 3 === 0 ? -Infinity : 181 + Math.floor(life() * 180)
    return {
      id,
      kind,
      joined,
      // Some of those who joined later leave for good within 12 weeks. Not the churning ones, which fill the list of
      // declining accounts.
      left: joined > 0 && life() < 0.34 && kind !== 'churning' ? joined + 7 + Math.floor(life() * 77) : Infinity,
      // Churning accounts are spread evenly over the cycle, so that some are always declining.
      phase: kind === 'churning' ? Math.round((index / ids.length) * 160) : phase,
      users: 5 + Math.floor(next() * 21),
      features: FEATURES.map((name) => ({ name, phase: Math.floor(next() * 200), share: 0.55 + next() * 0.45 })),
    }
  })
}

/** Yields the events with from <= occurred_at < to, both in milliseconds. */
export function* activity(seed, from, to) {
  const accounts = buildAccounts(seed)
  for (let start = Math.floor(from / DAY) * DAY; start < to; start += DAY) {
    const day = Math.round((start - EPOCH) / DAY)
    const weekday = new Date(start).getUTCDay()
    const attendance = weekday === 0 || weekday === 6 ? 0.08 : 0.72
    for (const account of accounts) {
      if (day < account.joined || day >= account.left) continue
      // New accounts take some weeks to make it a habit.
      if (account.joined > 0 && day >= account.joined + 7
        && random(seed, account.id, 'pause', Math.floor((day - account.joined) / 7))() < 0.12) continue
      const around = Math.max(1, Math.round(account.users * presence(account, day)))
      const features = account.features.filter((f) => position(day, 200, f.phase) < f.share).map((f) => f.name)
      for (let user = 0; user < around; user++) {
        const next = random(seed, account.id, user, day)
        if (next() >= attendance) continue
        const count = 2 + Math.floor(next() * 11)
        for (let n = 0; n < count; n++) {
          // Working hours, from 13:00 to 23:00 UTC.
          const at = start + Math.floor((13 + next() * 10) * 3_600_000)
          // Earlier features in the list are used more.
          const name = n === 0 || features.length === 0 ? 'session.started'
            : features[Math.floor(next() ** 2 * features.length)]
          if (at < from || at >= to) continue
          yield {
            event_id: uuid(seed, account.id, user, day, n),
            name,
            occurred_at: new Date(at).toISOString(),
            user_id: `${account.id}-u${user + 1}`,
            account_id: account.id,
            properties: { simulated: true },
          }
        }
      }
    }
  }
}
