# PostgreSQL stores and analyses the events

A column database such as ClickHouse is made for this kind of query. We use PostgreSQL because a single database gives us transactions, unique constraints and Row Level Security, and with them three guarantees: each event counts once, the rollup always matches the events, and no workspace sees another.

`daily_activity` has one row per day, account, end user and event name. Most screens read it instead of the events.

**Measured** with 2 million events in one workspace ([queries](../../bench/queries/README.md)): the overview takes 230 ms, 90 days of trends 405 ms, and a funnel by end user 1.1 s, without the cache. It stores 12,500 events per second.

**What it costs:** funnels read every event of their steps, and no index that we tried helped. The rollup takes about as much disk as the events when each end user does few things a day.

**Alternatives**
- *ClickHouse.* Faster for funnels and much smaller on disk. It removes duplicates in the background, so queries have to allow for them, and it would be a second database to operate, because accounts, keys and members still need the first one.
- *TimescaleDB.* Keeps PostgreSQL and compresses old data, but not every hosting service offers it. Our partitions by month already make it easy to delete old events.

**When to change it:** when a workspace reaches about **10 million events in 13 months**. The time of a funnel grows with the events it reads, so the 1.1 seconds would be around 5. This is an estimate from the measurement above, not another measurement. The events could move to ClickHouse as a second consumer of Kafka, without touching the API.
