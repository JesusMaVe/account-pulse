import assert from 'node:assert/strict'
import { afterEach, beforeEach, mock, test } from 'node:test'
import { Client, flush, init, track, type PulseError } from '../src/index.ts'

type Sent = { url: string; init: RequestInit; events: Record<string, unknown>[] }
let sent: Sent[] = []
let errors: PulseError[] = []
let answer: () => Response | Promise<Response>
const accepted = (rejected: object[] = []) => Response.json({ accepted: 1, rejected }, { status: 202 })
const settle = () => new Promise((resolve) => setImmediate(resolve))

beforeEach(() => {
  mock.timers.enable({ apis: ['setTimeout', 'Date'], now: Date.parse('2027-06-15T12:00:00Z') })
  sent = []
  errors = []
  answer = () => accepted()
  mock.method(globalThis, 'fetch', async (url: string, init: RequestInit) => {
    sent.push({ url, init, events: JSON.parse(init.body as string).events })
    return answer()
  })
})
afterEach(() => {
  mock.restoreAll()
  mock.timers.reset()
})

function client(options = {}) {
  const created = new Client({ key: 'pub_x', url: 'https://api.example.com/', onError: (error) => errors.push(error), ...options })
  created.identify({ userId: 'u1', accountId: 'acme' })
  return created
}

test('events travel together after the interval', async () => {
  const pulse = client()
  const properties = { plan: 'pro' }
  pulse.track('login', properties)
  properties.plan = 'changed later'
  mock.timers.tick(2000)
  pulse.track('report.created')
  assert.equal(sent.length, 0)
  mock.timers.tick(3000)
  await settle()
  assert.equal(sent.length, 1)
  assert.equal(sent[0]!.url, 'https://api.example.com/v1/events')
  assert.equal(sent[0]!.init.keepalive, true)
  const [first, second] = sent[0]!.events
  assert.match(first!.event_id as string, /^[0-9a-f-]{36}$/)
  assert.deepEqual({ ...first, event_id: '' }, {
    event_id: '', name: 'login', occurred_at: '2027-06-15T12:00:00.000Z', user_id: 'u1', account_id: 'acme', properties: { plan: 'pro' },
  })
  assert.equal(second!.occurred_at, '2027-06-15T12:00:02.000Z')
})

test('many events are split by count and by size', async () => {
  const pulse = client()
  for (let i = 0; i < 250; i++) pulse.track('login')
  await pulse.flush()
  assert.deepEqual(sent.map(({ events }) => events.length), [100, 100, 50])
  sent = []
  for (let i = 0; i < 10; i++) pulse.track('login', { text: 'ñ'.repeat(3500) })
  await pulse.flush()
  assert.equal(sent.flatMap(({ events }) => events).length, 10)
  for (const { init } of sent) assert.ok(new TextEncoder().encode(init.body as string).length < 31_000)
})

test('a retry sends the same events, after the wait the API asks for', async () => {
  const pulse = client()
  pulse.track('login')
  answer = () => new Response('', { status: 429, headers: { 'retry-after': '7' } })
  await pulse.flush()
  assert.equal(errors[0]!.willRetry, true)
  answer = () => accepted()
  mock.timers.tick(6900)
  await settle()
  assert.equal(sent.length, 1)
  mock.timers.tick(100)
  await settle()
  assert.equal(sent.length, 2)
  assert.equal(sent[1]!.init.body, sent[0]!.init.body)
})

test('without an answer it waits longer each time, and keeps the order', async () => {
  const pulse = client()
  mock.method(Math, 'random', () => 1)
  answer = () => Promise.reject(new TypeError('Failed to fetch'))
  pulse.track('first')
  await pulse.flush()
  pulse.track('second')
  for (const wait of [1000, 2000, 4000]) {
    const before = sent.length
    mock.timers.tick(wait - 1)
    await settle()
    assert.equal(sent.length, before)
    mock.timers.tick(1)
    await settle()
    assert.equal(sent.length, before + 1)
  }
  assert.deepEqual(sent.at(-1)!.events.map(({ name }) => name), ['first', 'second'])
})

test('what the API refuses is reported and not repeated', async () => {
  const pulse = client()
  answer = () => accepted([{ index: 0, code: 'invalid_name', message: 'name is wrong' }])
  pulse.track(' ')
  await pulse.flush()
  answer = () => Response.json({ code: 'invalid_key', message: 'The API key is wrong' }, { status: 401 })
  pulse.track('login')
  await pulse.flush()
  mock.timers.tick(600_000)
  await settle()
  assert.equal(sent.length, 2)
  assert.deepEqual(errors.map(({ code, willRetry }) => [code, willRetry]), [['invalid_name', false], ['invalid_key', false]])
})

test('identify keeps only the two IDs, and nothing is sent without them', async () => {
  const pulse = client()
  pulse.identify({ userId: 'u2', accountId: 'acme', email: 'ana@example.com' } as never)
  pulse.track('login')
  pulse.identify(null)
  pulse.track('ignored')
  await pulse.flush()
  assert.equal(sent[0]!.events.length, 1)
  assert.ok(!(sent[0]!.init.body as string).includes('ana@'))
  assert.equal(errors[0]!.code, 'not_identified')
})

test('mistakes and failures never reach the page', async () => {
  track('before init')
  await flush()
  init(undefined as never)
  track('no options')
  const pulse = client({ onError: () => { throw new Error('the page is broken too') } })
  const loop: Record<string, unknown> = {}
  loop.self = loop
  pulse.track('circular', loop as never)
  pulse.identify({} as never)
  pulse.track('by nobody')
  await pulse.flush()
  assert.equal(sent.length, 0)
  pulse.identify({ userId: 'u1', accountId: 'acme' })
  pulse.track('login', { text: 'x'.repeat(50_000) })
  mock.method(globalThis, 'fetch', () => { throw new Error('blocked') })
  pulse.track('login')
  await pulse.flush()
})

test('leaving the page sends what is waiting, and a long outage does not fill the memory', async () => {
  const page = new EventTarget() as EventTarget & { visibilityState: string }
  page.visibilityState = 'hidden'
  Object.assign(globalThis, { document: page, addEventListener: () => {} })
  try {
    const pulse = client()
    pulse.track('login')
    page.dispatchEvent(new Event('visibilitychange'))
    assert.equal(sent.length, 1)
    assert.equal(sent[0]!.init.keepalive, true)
    await settle()
    answer = () => new Response('', { status: 503 })
    for (let i = 0; i < 1500; i++) pulse.track(`e${i}`)
    await settle()
    answer = () => accepted()
    sent = []
    mock.timers.tick(60_000)
    for (let i = 0; i < 20; i++) await settle()
    const names = sent.flatMap(({ events }) => events.map(({ name }) => name))
    assert.ok(names.length <= 1000 && names.length >= 900, String(names.length))
    assert.equal(names.at(-1), 'e1499')
    assert.ok(errors.some(({ code }) => code === 'queue_full'))
  } finally {
    Object.assign(globalThis, { document: undefined, addEventListener: undefined })
  }
})
