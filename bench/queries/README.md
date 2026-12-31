# Dashboard queries on 2 million events

`run.sh` creates a database with the same volume every time (2.2 million events in 13 months, 500 accounts and about 25,000 end users in the measured workspace), calls the API without its cache, and saves the time and the plan of each query.

```sh
docker compose -f infra/compose.yaml --profile app build api
bench/queries/run.sh after
```

Median of 9 requests, after 3 to warm up. Both versions ran on the same data, in Docker on a laptop, so compare the columns and not the absolute numbers.

| Query | Before | After |
|---|---:|---:|
| Overview | 869 ms | 230 ms |
| Accounts | 394 ms | 150 ms |
| One account | 56 ms | 48 ms |
| Trends, 90 days | 906 ms | 405 ms |
| Trends of one account | 15 ms | 11 ms |
| Funnel by account | 692 ms | 730 ms |
| Funnel by user | 1,189 ms | 1,081 ms |
| Retention | 6 ms | 7 ms |

The plans are in [`before`](before) and [`after`](after). Queries under 5 ms are not in them, so the file for retention is empty.

## What changed

- **Group by end user, then count.** `count(DISTINCT user_id)` sorted every row on disk. The overview also read the same rows twice.
- **Plan with the real values.** After a few runs PostgreSQL reused a plan made without knowing the dates. For trends it expected 6 rows and got 447,595, so it chose to sort. Dashboard transactions now set `plan_cache_mode = force_custom_plan`.
- **16 MB of `work_mem`**, only in those transactions.

## What did not

Funnels read every event of their steps, and the differences above are noise. Two covering indexes were tried on `events`, by user and by event name. They took a similar query from 630 ms to 689 and 606 ms, and each added 183 MB to a 420 MB table, so neither was kept.

## Cache

The API keeps each answer in Redis for 60 seconds (`QUERY_CACHE_TTL`), so the dashboard can be up to a minute late. The key has the workspace, the query, its parameters and the date. If Redis is down, every answer is computed.
