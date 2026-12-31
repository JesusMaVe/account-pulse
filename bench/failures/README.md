# What happens when each component fails

**In every case below, each accepted event was stored exactly once.** `run.sh` sends 1,000 events per second, kills one component with `SIGKILL`, starts it again and compares what was accepted with the `events` table and with the rollup.

```sh
docker compose -f infra/compose.yaml --profile app --profile monitoring up -d --build --wait
bench/failures/run.sh
```

| Killed | Down for | Other answers of the API | Slowest batch accepted after | All stored after | Lost | Counted twice |
|---|---:|---|---:|---:|---:|---:|
| worker | 15 s | none | 0.2 s | 32 s | 0 | 0 |
| redis | 15 s | none | 0.2 s | 12 s | 0 | 0 |
| postgres | 15 s | none | 0.1 s | 12 s | 0 | 0 |
| postgres | 45 s | none | 3.0 s | 34 s | 0 | 0 |
| kafka | 15 s | 1484 × 503 | 32.8 s | 19 s | 0 | 0 |
| api | 10 s | 1876 × no answer | 19.3 s | 11 s | 0 | 0 |

*All stored after* counts from the moment the component starts again, and the client keeps sending for about 10 more seconds, so it is never much less than that. The client repeats each batch until it is accepted, as the SDK does.

## What users notice

- **Worker:** nothing when sending. The dashboard falls behind. Kafka takes up to 45 seconds to notice that a consumer died without saying so, which is most of the 32.
- **Redis:** nothing. Meanwhile there is no rate limit and no cache.
- **PostgreSQL:** nothing when sending with a key that was already in use. New keys get `503`. The dashboard does not work.
- **Kafka:** `503`, because the API only accepts what Kafka has. Events wait in the page, so **those of a page that closes meanwhile are lost**.
- **API:** no answer, with the same consequence. Everyone has to sign in to the dashboard again.

## What this test found

- After 30 seconds without PostgreSQL the API stopped answering: 308 requests timed out. Keys left the cache, and every request waited for its turn to ask for them. Now a key keeps its last known answer during an outage.
- Without Kafka, the API logged an error for each event, with the ID of the end user in it. Now it logs one for each batch, without it.

## What it does not cover

- **A power cut or a lost disk.** There is a single Kafka node, and it confirms events before the operating system writes them to disk. Killing the process does not lose them, but losing the machine can. Only more replicas would fix it.
- Two components failing at once, and a slow network instead of a dead component.
