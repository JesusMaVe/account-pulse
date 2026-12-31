# account-pulse SDK

Sends events from a web page to account-pulse. No dependencies. It is not published to npm; build it with `npm ci && npm run build`.

```ts
import { init, identify, track } from '@account-pulse/sdk'

init({ key: 'pub_...', url: 'https://pulse.example.com' })
identify({ userId: 'u_123', accountId: 'acme' })
track('report.exported', { format: 'pdf' })
```

- **`init`** takes the ingestion key, which must allow the origin of the page. Import keys never go in a page.
- **`identify`** takes only two IDs, so names and emails cannot be sent by mistake. Call `identify(null)` when the person signs out. Events tracked before `identify` are ignored.
- **`track`** never throws and returns at once. Events travel together every 5 seconds, or sooner if 100 are waiting.
- **`flush`** sends what is waiting now, for example before a redirect.

## What happens when something fails

| Case | What the SDK does |
|---|---|
| No network, `429` or `503` | Tries again with the same `event_id` and `occurred_at`, waiting longer each time or as long as `Retry-After` says |
| An event is refused | Reports it to `onError` and does not repeat it |
| The page is hidden or closed | Sends up to 30 KB with `keepalive`, which outlives the page |
| A long outage | Keeps the latest 1,000 events and drops the oldest |

Events wait in memory, so those that could not be sent before the page closed are lost.
