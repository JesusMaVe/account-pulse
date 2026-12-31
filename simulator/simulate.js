// Sends simulated activity through the public API.
//
//   node simulate.js import [--months 6]   history, with IMPORT_KEY
//   node simulate.js live [--hours 6]      the latest hours, with INGESTION_KEY; meant to run every few minutes
import { parseArgs } from 'node:util'
import { activity } from './activity.js'

const BATCH = 500
const CONCURRENCY = 4
const { positionals: [mode], values } = parseArgs({
  allowPositionals: true,
  options: { months: { type: 'string', default: '6' }, hours: { type: 'string', default: '6' } },
})
const url = `${process.env.API_URL ?? 'http://localhost:8080'}/v1/events`
const key = { import: process.env.IMPORT_KEY, live: process.env.INGESTION_KEY }[mode]
if (!key) {
  console.error('Usage: IMPORT_KEY=... node simulate.js import [--months 6]\n'
    + '       INGESTION_KEY=... node simulate.js live [--hours 6]')
  process.exit(1)
}

const now = Date.now()
const from = new Date(now)
if (mode === 'import') from.setUTCMonth(from.getUTCMonth() - Number(values.months))
else from.setTime(now - Number(values.hours) * 3_600_000)
if (Number.isNaN(from.getTime())) throw new Error('--months and --hours must be numbers')

/** Retries the same batch, with the same event IDs, until it is accepted or clearly wrong. */
async function send(events) {
  for (let attempt = 0; ; attempt++) {
    let problem
    let wait = Math.min(15_000, 500 * 2 ** attempt)
    try {
      const response = await fetch(url, {
        method: 'POST',
        headers: { authorization: `Bearer ${key}`, 'content-type': 'application/json' },
        body: JSON.stringify({ events }),
        signal: AbortSignal.timeout(20_000),
      })
      const body = await response.text()
      if (response.status === 202) {
        const { rejected } = JSON.parse(body)
        if (rejected.length > 0) throw Object.assign(new Error(`Rejected: ${JSON.stringify(rejected[0])}`), { fatal: true })
        return
      }
      problem = new Error(`HTTP ${response.status}: ${body.slice(0, 300)}`)
      wait = Math.max(wait, 1000 * (Number(response.headers.get('retry-after')) || 0))
      problem.fatal = response.status < 500 && response.status !== 429
    } catch (error) {
      problem = error
    }
    if (problem.fatal || attempt === 7) throw problem
    await new Promise((resolve) => setTimeout(resolve, wait))
  }
}

function* batches(events) {
  let batch = []
  for (const event of events) {
    batch.push(event)
    if (batch.length === BATCH) {
      yield batch
      batch = []
    }
  }
  if (batch.length > 0) yield batch
}

let sent = 0
const pending = batches(activity(process.env.SEED ?? 'fieldnote', from.getTime(), now))
await Promise.all(Array.from({ length: CONCURRENCY }, async () => {
  for (const batch of pending) {
    await send(batch)
    sent += batch.length
  }
}))
console.log(`Sent ${sent} events from ${from.toISOString()} to ${new Date(now).toISOString()}`)
