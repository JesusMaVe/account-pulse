// Sends a constant number of events per second, whatever the API takes to answer. See run.sh.
import { check } from 'k6'
import http from 'k6/http'

const BATCH = 100 // The most that the SDK sends at once
const NAMES = ['session.started', 'note.created', 'dashboard.viewed', 'comment.added', 'report.exported']
const keys = __ENV.KEYS.split(',')

export const options = {
  scenarios: {
    events: {
      executor: 'constant-arrival-rate',
      rate: Number(__ENV.RATE) / BATCH,
      duration: __ENV.DURATION,
      preAllocatedVUs: 100,
      maxVUs: 400,
    },
  },
  summaryTrendStats: ['med', 'p(95)', 'p(99)', 'max'],
}

function uuid() {
  const hex = () => Math.floor(Math.random() * 0x10000).toString(16).padStart(4, '0')
  return `${hex()}${hex()}-${hex()}-4${hex().slice(1)}-a${hex().slice(1)}-${hex()}${hex()}${hex()}`
}

export default function () {
  const now = new Date().toISOString()
  const events = Array.from({ length: BATCH }, () => {
    const user = Math.floor(Math.random() * 10000)
    return {
      event_id: uuid(), occurred_at: now, name: NAMES[Math.floor(Math.random() * NAMES.length)],
      user_id: `user-${user}`, account_id: `account-${user % 500}`, properties: { source: 'k6' },
    }
  })
  const response = http.post(`${__ENV.API}/v1/events`, JSON.stringify({ events }), {
    headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${keys[__ITER % keys.length]}` },
  })
  check(response, { accepted: (r) => r.status === 202 })
}

export function handleSummary({ metrics }) {
  const { http_req_duration: time, checks, iterations, dropped_iterations: dropped } = metrics
  return {
    stdout: [
      Math.round(iterations.values.count * BATCH), Math.round(time.values.med), Math.round(time.values['p(95)']),
      checks.values.fails, dropped ? dropped.values.count : 0, checks.values.passes * BATCH,
    ].join(' ') + '\n',
  }
}
