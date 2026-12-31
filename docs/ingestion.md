# Ingestion

The format of an Event and its limits are in [ADR 0004](adr/0004-event-contract.md).

## Guarantees

- **Accepted Events are not lost.** The API returns `202` only after Kafka acknowledges with `acks=all`. The worker commits its offset after the PostgreSQL transaction, and retries transient failures without limit.
- **Repeated Events count once.** Kafka can redeliver and clients can retry, so the same Event may arrive several times. The unique constraint drops the copies, and rollups only add rows that were really inserted.
- **The limit is Kafka's disk.** There is a single Kafka node, so losing its disk loses what the worker had not stored yet. Messages are kept for 3 days, which is how long PostgreSQL can be down before Events are lost.

| Status | Meaning | What the client should do |
|---|---|---|
| `202` | At least one Event was accepted; `rejected` lists the others | Do not retry |
| `400`, `413` | Nothing in the batch is usable, or it is too large | Do not retry |
| `401`, `403` | Wrong or revoked key, or an origin that is not allowed | Do not retry |
| `429` | The key sends too often | Wait for `Retry-After`, then retry the same batch |
| `503` | Kafka did not answer, or PostgreSQL did not and the key is new | Retry the same batch, with the same `event_id` and `occurred_at` |

## Keys

Ingestion keys (`pub_...`) go in the customer's web page, so **anyone can read them**. With one, an attacker can:

- Send forged Events to that Workspace, for any Account or End User, from the last 7 days. These distort its numbers and cannot be told apart from real ones.
- Use up the rate limit of that key, so real Events have to wait.

They cannot read data, write to another Workspace or import old history. The list of allowed origins stops other web pages from using the key, but not scripts: any client other than a browser can invent its `Origin` header, or leave it out.

If a key is abused, revoke it with `admin revoke-key <prefix>`; it stops working in less than a minute. The Events it sent remain. Customers that need trustworthy numbers should send Events from their server.

Import keys (`imp_...`) accept Events up to 12 months old. They are secret, and requests that carry an `Origin` header are refused.

## Rate limit

Each key has its own limit, counted in Redis so that every instance of the API shares it. After a quiet period a key can send a burst, and then a steady rate:

| Key | Requests per second | Burst |
|---|---|---|
| Ingestion | 20 | 200 |
| Import | 100 | 1,000 |

**If Redis does not answer, requests pass without a limit.** Refusing them would lose Events from pages that close before they can retry. The API waits at most 200 ms, then leaves Redis alone for 5 seconds before trying again. Requests with a wrong key are not limited, since they are refused before this check.

## Invalid messages

The API validates every Event, so a message in `events.dlt` points to a bug or to someone writing directly to Kafka. Each one keeps its original key and value, plus the headers `reason`, `original-partition` and `original-offset`. They are kept for 14 days. To read them:

```sh
docker exec account-pulse-kafka-1 /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server localhost:19092 \
  --topic events.dlt --from-beginning --timeout-ms 5000 --formatter-property print.headers=true
```

## Rollups

`daily_activity` has one row per Account, End User, Event name and Day, updated in the same transaction as `events`. If they ever disagree, `admin rebuild-rollups <workspace>` recomputes them while the worker waits.
