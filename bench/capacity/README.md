# Capacity

**It sustains 12,500 events per second, with a p95 of 19 ms.** From about 15,000 PostgreSQL stores them more slowly than they arrive.

This is the limit of one laptop with everything on it, k6 included. **It is not the capacity of the public demo**, whose API keys are also limited to far less.

```sh
docker compose -f infra/compose.yaml --profile app --profile monitoring up -d --build --wait
bench/capacity/run.sh 5000 10000 12500 15000 20000 25000
```

Each row is 30 seconds at a constant rate, in batches of 100 events from 10,000 end users in 500 accounts. k6 keeps sending even if the API slows down, as real clients do. The workspace is deleted at the end.

| Target/s | Sent/s | Median | p95 | Requests not accepted | Most waiting | Time to catch up | CPU api | worker | postgres | kafka |
|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 5000 | 5003 | 10 ms | 15 ms | 0 | 234 | 1 s | 33% | 37% | 75% | 21% |
| 10000 | 10003 | 9 ms | 17 ms | 0 | 3801 | 3 s | 50% | 40% | 141% | 54% |
| 12500 | 12503 | 9 ms | 19 ms | 0 | 3334 | 4 s | 47% | 26% | 151% | 19% |
| 15000 | 15003 | 8 ms | 19 ms | 0 | 46570 | 3 s | 57% | 35% | 172% | 37% |
| 20000 | 3356 | 16100 ms | 27796 ms | 5430 | 19491 | 0 s | 172% | 80% | 215% | 185% |
| 25000 | 18873 | 1522 ms | 2955 ms | 1838 | 378357 | 34 s | 148% | 38% | 161% | 93% |

*Most waiting* is the longest queue between the API and the database. For CPU, 100% is one of the eight.

Measured on a MacBook Air with an Apple M1 and 8 GB, on macOS 27.2.1. Docker 29.10.2 has 8 CPUs and 4 GB. The API and the worker are limited to 512 MB each, with a heap of 192 MB, as in the demo.

## What gives way first

**Storing, from about 15,000 per second.** The API keeps answering in milliseconds, while the queue grows and empties afterwards: events arrive late, but none is lost. The script checks that every accepted event was stored. Each consumer of the worker waits for one connection to PostgreSQL. Adding a third one, the most that three partitions allow, shows that this is the limit:

| At 17,500 events/s | Most waiting | Time to catch up |
|---|---:|---:|
| 2 consumers | 181,159 | 19 s |
| 3 consumers | 93,471 | 9 s |

The worker now uses three.

**The API, at about 20,000 per second.** Its heap reached 93% of the 192 MB, and garbage collection stopped it for up to 38% of the time. Requests piled up, which used even more memory, so it accepted *less* than before instead of staying at its maximum. Of four runs at this rate, two collapsed and two did not.

## What to do with more traffic

1. Up to about 12,500 per second, nothing.
2. Beyond that, more partitions with a consumer for each, while PostgreSQL has CPU left.
3. Around 20,000, more memory for the API or a second instance. The rate limit is already shared through Redis, but the dashboard sessions are not ([ADR 0006](../../docs/adr/0006-dashboard-sessions.md)).

These runs are short. They do not show what happens when the tables no longer fit in memory.
