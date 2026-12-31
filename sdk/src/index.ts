export interface Options {
  /** An ingestion key, `pub_...`. Never an import key: anyone can read what a page contains. */
  key: string
  /** Where the API is, such as `https://pulse.example.com`. */
  url: string
  /** How long events wait to travel together, in milliseconds. 5 seconds by default. */
  flushInterval?: number
  /** Learns about events that will not be stored, and failed attempts that will be repeated. */
  onError?: (error: PulseError) => void
}

/** Only IDs. There is nowhere to put a name or an email, and the API refuses IDs with an `@`. */
export interface Identity {
  userId: string
  accountId: string
}

export type Properties = Record<string, string | number | boolean | null>

export interface PulseError {
  code: string
  message: string
  /** Whether the events are still waiting to be sent. */
  willRetry: boolean
}

interface Event {
  event_id: string
  name: string
  occurred_at: string
  user_id: string
  account_id: string
  properties: Properties
}

const MAX_QUEUE = 1000
const MAX_BATCH = 100
// Browsers allow 64 KiB in all the requests that outlive the page. This leaves room for two at once.
const MAX_BYTES = 30_000
const MAX_WAIT = 60_000
const TIMEOUT = 20_000

export class Client {
  #options: Options
  #identity: Identity | undefined
  // Already serialized: later changes to the properties must not change what happened, and a retry sends the same bytes.
  #queue: string[] = []
  #timer: ReturnType<typeof setTimeout> | undefined
  #sending: Promise<boolean> | undefined
  #failures = 0

  constructor(options: Options) {
    this.#options = options
    this.#safely(() => {
      if (typeof document === 'undefined') return
      // Phones often close a page without `pagehide`, so being hidden may be the last chance.
      document.addEventListener('visibilitychange', () => document.visibilityState === 'hidden' && this.#leave())
      addEventListener('pagehide', () => this.#leave())
    })
  }

  /** Says who does what comes next. With `null`, nobody: for when they sign out. */
  identify(identity: Identity | null): void {
    this.#safely(() => {
      this.#identity = undefined
      if (identity === null) return
      const { userId, accountId } = identity
      if (!userId || !accountId) this.#report('invalid_identity', 'identify needs userId and accountId', false)
      else this.#identity = { userId: String(userId), accountId: String(accountId) }
    })
  }

  track(name: string, properties: Properties = {}): void {
    this.#safely(() => {
      if (!this.#identity) {
        this.#report('not_identified', `"${name}" was ignored: call identify first`, false)
        return
      }
      const event: Event = {
        event_id: uuid(),
        name,
        occurred_at: new Date().toISOString(),
        user_id: this.#identity.userId,
        account_id: this.#identity.accountId,
        properties,
      }
      const text = JSON.stringify(event)
      if (size(text) > MAX_BYTES) {
        this.#report('event_too_large', `"${name}" was ignored: its properties are too large`, false)
        return
      }
      this.#queue.push(text)
      this.#trim()
      if (this.#queue.length >= MAX_BATCH && this.#failures === 0) void this.flush()
      else this.#schedule(this.#options.flushInterval ?? 5000)
    })
  }

  /** Sends what is waiting. Finishes when the queue is empty or an attempt fails, and never throws. */
  async flush(): Promise<void> {
    while (this.#queue.length > 0 || this.#sending) {
      this.#sending ??= this.#send(this.#take()).finally(() => (this.#sending = undefined))
      if (!(await this.#sending)) return
    }
  }

  #leave(): void {
    // What is being sent already outlives the page. Only this much more fits.
    if (this.#queue.length > 0) void this.#send(this.#take())
  }

  /** A long outage must not fill the memory of the page. */
  #trim(): void {
    const extra = this.#queue.length - MAX_QUEUE
    if (extra <= 0) return
    this.#queue.splice(0, extra)
    this.#report('queue_full', `The ${extra} oldest events were dropped because too many are waiting`, false)
  }

  #take(): string[] {
    let bytes = 0
    let count = 0
    while (count < Math.min(MAX_BATCH, this.#queue.length)) {
      bytes += size(this.#queue[count]!) + 1
      if (count > 0 && bytes > MAX_BYTES) break
      count++
    }
    return this.#queue.splice(0, count)
  }

  /** Returns false if the events went back to the queue. */
  async #send(batch: string[]): Promise<boolean> {
    let wait = 0
    let problem: string
    try {
      const response = await fetch(`${this.#options.url.replace(/\/+$/, '')}/v1/events`, {
        method: 'POST',
        headers: { authorization: `Bearer ${this.#options.key}`, 'content-type': 'application/json' },
        body: `{"events":[${batch.join(',')}]}`,
        keepalive: true,
        credentials: 'omit',
        signal: AbortSignal.timeout(TIMEOUT),
      })
      if (response.status < 500 && response.status !== 429) {
        this.#failures = 0
        await this.#explain(response)
        return true
      }
      wait = 1000 * (Number(response.headers.get('retry-after')) || 0)
      problem = `The API answered ${response.status}`
    } catch (error) {
      problem = `The API did not answer: ${String(error)}`
    }
    // They keep their event_id and occurred_at, so if the API did store them, the copies are dropped.
    this.#queue.unshift(...batch)
    this.#trim()
    const backoff = Math.min(MAX_WAIT, 1000 * 2 ** this.#failures++)
    this.#report('not_sent', problem, true)
    // At random, so that all the open pages do not come back at the same moment.
    this.#schedule(Math.max(wait, backoff * (0.5 + Math.random() / 2)), true)
    return false
  }

  /** Reports what the API refused. Sending it again would give the same answer. */
  async #explain(response: Response): Promise<void> {
    try {
      const body = await response.json()
      if (!response.ok && !body.rejected) this.#report(body.code, body.message, false)
      for (const { code, message } of body.rejected ?? []) this.#report(code, message, false)
    } catch {
      if (!response.ok) this.#report('refused', `The API answered ${response.status}`, false)
    }
  }

  #schedule(delay: number, replace = false): void {
    if (this.#timer !== undefined && !replace) return
    clearTimeout(this.#timer)
    this.#timer = setTimeout(() => {
      this.#timer = undefined
      void this.flush()
    }, delay)
    // In Node, waiting to send must not keep the process open.
    ;(this.#timer as { unref?: () => void }).unref?.()
  }

  #report(code: string, message: string, willRetry: boolean): void {
    try {
      this.#options.onError?.({ code, message, willRetry })
    } catch { /* The page's own mistake must not stop the queue. */ }
  }

  /** Measuring a product must never break it. */
  #safely(action: () => void): void {
    try {
      action()
    } catch (error) {
      this.#report('sdk_error', String(error), false)
    }
  }
}

function size(text: string): number {
  return new TextEncoder().encode(text).length
}

function uuid(): string {
  // randomUUID only exists on HTTPS pages and localhost.
  if (typeof crypto.randomUUID === 'function') return crypto.randomUUID()
  const bytes = crypto.getRandomValues(new Uint8Array(16))
  bytes[6] = (bytes[6]! & 0x0f) | 0x40
  bytes[8] = (bytes[8]! & 0x3f) | 0x80
  const hex = Array.from(bytes, (byte) => byte.toString(16).padStart(2, '0')).join('')
  return hex.replace(/^(.{8})(.{4})(.{4})(.{4})(.{12})$/, '$1-$2-$3-$4-$5')
}

let client: Client | undefined

/** Call it once, before the rest. */
export function init(options: Options): void {
  client = new Client(options)
}

export function identify(identity: Identity | null): void {
  client?.identify(identity)
}

export function track(name: string, properties?: Properties): void {
  client?.track(name, properties)
}

export async function flush(): Promise<void> {
  await client?.flush()
}
