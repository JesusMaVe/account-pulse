// Sends 1,000 events per second and, like the SDK, repeats each batch until it is accepted. Then it reports what it saw.
import { randomUUID } from 'node:crypto'

const [seconds] = process.argv.slice(2).map(Number)
const BATCH = 50
const answers = {}
let accepted = 0
let slowest = 0

async function send(n) {
  const occurred_at = new Date().toISOString()
  const body = JSON.stringify({
    events: Array.from({ length: BATCH }, (_, i) => ({
      event_id: randomUUID(), occurred_at, name: 'failure.test', user_id: `u${(n * BATCH + i) % 700}`, account_id: `a${i}`,
    })),
  })
  const start = Date.now()
  for (let attempt = 0; ; attempt++) {
    let status = 'no answer'
    try {
      const response = await fetch('http://127.0.0.1:8080/v1/events', {
        method: 'POST', body, signal: AbortSignal.timeout(15_000),
        headers: { authorization: `Bearer ${process.env.KEY}`, 'content-type': 'application/json' },
      })
      await response.text()
      status = response.status
    } catch { /* The connection failed or timed out. */ }
    answers[status] = (answers[status] ?? 0) + 1
    if (status === 202) break
    if (typeof status === 'number' && status !== 429 && status < 500) throw new Error(`HTTP ${status}`)
    await new Promise((resolve) => setTimeout(resolve, Math.min(4000, 250 * 2 ** attempt) * (0.5 + Math.random() / 2)))
  }
  accepted += BATCH
  slowest = Math.max(slowest, Date.now() - start)
}

const pending = []
for (let n = 0; n < seconds * 20; n++) {
  pending.push(send(n))
  await new Promise((resolve) => setTimeout(resolve, 50))
}
await Promise.all(pending)
const others = Object.entries(answers).filter(([status]) => status !== '202').map(([status, n]) => `${n} × ${status}`)
console.log([accepted, (slowest / 1000).toFixed(1), others.join(', ') || 'none'].join('|'))
