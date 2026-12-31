# Kafka sits between the API and PostgreSQL

The API answers `202` once Kafka has the events, and the worker stores them later. So a slow or stopped database does not reach whoever sends events, and traffic peaks wait in a queue.

**Measured:** with PostgreSQL down for 45 seconds under 1,000 events per second, every batch was accepted within 3 seconds and none was lost ([failures](../../bench/failures/README.md)). At 17,500 per second, more than the database can store, the queue reached 93,000 events and emptied in 9 seconds ([capacity](../../bench/capacity/README.md)).

**What it costs:** it is one more service, and the one that uses most memory (about 420 MB). The dashboard is a little late. A message can arrive twice, so every event needs an ID and the database has to drop the copies.

**Alternatives**
- *Insert straight into PostgreSQL.* Much simpler, and enough for the volume of the demo. But a database outage would become an outage for every customer's product.
- *A queue table in PostgreSQL.* No new service, but it fails together with the database, which is what we want to avoid.
- *Redis Streams.* Lighter, but our Redis keeps nothing on disk and can lose everything.

**When to change it:** not because of volume: the database reaches its limit first, at about 12,500 events per second. What it cannot survive is losing its disk. With real customers, the first change is three replicas, whatever the volume.
