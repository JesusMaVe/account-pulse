# One codebase that runs as two processes

The API and the worker are the same application and the same Docker image. The Spring profile decides which one starts. They share the event format, the validation and the migrations, so both always agree on them, and a change to all of them is a single pull request.

They still run apart because they fail and grow in different ways: with the worker stopped for 15 seconds, the API accepted everything as usual ([failures](../../bench/failures/README.md)).

**What it costs:** both are deployed together, even if only one changes. Each carries the libraries of the other, which adds a little memory and startup time.

**Alternatives**
- *A single process.* Saves about 240 MB, but heavy queries, ingestion and storage would compete for the same memory, and a crash would stop all three.
- *Microservices with their own repositories.* They let teams work and deploy separately. Here there is one team, and the price would be keeping versions of the event format compatible between repositories.

**When to change it:** not because of volume. Up to 12,500 events per second one instance of each is enough, and beyond that either can have more instances without splitting the code ([capacity](../../bench/capacity/README.md)). The API that receives events and the one of the dashboard would be worth separating first, if heavy queries started to delay ingestion. It has not been measured with both at once.
