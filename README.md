# account-pulse

[Español](README.es.md)

When a company stops using your product, you often find out when it cancels. account-pulse shows it earlier: it measures how whole customer companies use a B2B product, and which ones are losing end users.

![The accounts of a workspace, with those that lost the most end users first](docs/images/accounts.png)

> The demo data is simulated. "Fieldnote" and its customers do not exist.

It also has trends, weekly retention, and funnels in which different people of the same company can complete each step:

![A funnel with four steps, counted by end user](docs/images/funnel.png)

## How it works

```mermaid
flowchart LR
  sdk[SDK or server] -->|events| api[API]
  api -->|202 once acknowledged| kafka[(Kafka)]
  kafka --> worker[Worker]
  worker -->|one transaction| pg[(PostgreSQL)]
  worker -.->|invalid messages| dlt[(Dead-letter topic)]
  pg --> api
  redis[(Redis)] <-->|rate limit, cached answers| api
  api --> dashboard[Dashboard]
```

- **An accepted event is not lost, and counts once.** The API answers only when Kafka has it, and the database drops the copies.
- **A workspace never sees another.** PostgreSQL enforces it, besides each query.
- **Kafka has a single node, so losing its disk loses the events that were not stored yet.** This is a deliberate limit of the demo.

## Measured results

On a MacBook Air (M1, 8 GB) with everything running on it. They are not the capacity of the public demo.

| | |
|---|---|
| Events stored, sustained | [12,500 per second](bench/capacity/README.md), with a p95 of 19 ms |
| First limit | PostgreSQL, from about 15,000 per second |
| Killing the worker, Redis, Kafka, PostgreSQL or the API under load | [0 accepted events lost, 0 counted twice](bench/failures/README.md) |
| Overview with 2 million events | [869 ms before optimizing, 230 ms after](bench/queries/README.md) |

Why it is built this way: [decisions](docs/adr), with their alternatives and when each one should change.

## What is in each folder

| Folder | Contents |
|---|---|
| `backend/` | Java 17 and Spring Boot. One codebase that starts as `api`, `worker` or `admin` depending on the profile |
| `web/` | Svelte 5 dashboard with [ui-sdk](https://ui-sdk.dev) components, served by the API as static files |
| `sdk/` | [TypeScript SDK](sdk/README.md) to send events from a web page |
| `simulator/` | Generates the activity of a fictional SaaS and sends it through the API |
| `bench/` | [Capacity](bench/capacity/README.md), [failures](bench/failures/README.md) and [query times](bench/queries/README.md) on 2 million events |
| `infra/` | Docker Compose for the local environment |
| `docs/` | [Ingestion](docs/ingestion.md), [deployment](docs/deployment.md) and [decisions](docs/adr) |

Terms such as Account, End User and Declining are defined in [GLOSSARY.md](GLOSSARY.md).

## Run it locally

You need Docker, and Node 22 or later for the simulator.

```sh
docker compose -f infra/compose.yaml --profile app up -d --build --wait

# Administration commands run in a one-off container
admin() { docker compose -f infra/compose.yaml --profile app run --rm --no-deps -T -e SPRING_PROFILES_ACTIVE=admin api "$@"; }
admin create-workspace demo "Fieldnote (simulated data)"
admin create-member demo demo@example.com               # for the "Open the demo" button
admin create-key demo import                            # copy the key it prints
IMPORT_KEY=imp_... node simulator/simulate.js import    # 6 months of history
admin set-account-names demo demo-accounts.json
```

Open <http://localhost:8080> and choose **Open the demo**. For a member of your own, run `admin create-member demo you@example.com`, which prints the password. To send your own event, create an ingestion key with the origins allowed to use it:

```sh
admin create-key demo ingestion http://localhost:5173

curl -i http://localhost:8080/v1/events \
  -H "Authorization: Bearer pub_..." -H "Content-Type: application/json" \
  -d "{\"events\":[{\"event_id\":\"$(uuidgen)\",\"name\":\"report.exported\",\"occurred_at\":\"$(date -u +%Y-%m-%dT%H:%M:%SZ)\",\"user_id\":\"u1\",\"account_id\":\"alder-freight\"}]}"
```

## Watch it work

```sh
docker compose -f infra/compose.yaml --profile app --profile monitoring up -d
```

Grafana, at <http://localhost:3001>, shows events per second, latency, errors and how far behind the worker is. It only runs locally: the public demo does not expose its metrics.

## Develop

This needs Java 17. Start only PostgreSQL, Kafka and Redis, and run each part from its folder:

```sh
docker compose -f infra/compose.yaml up -d --wait
cd backend && ./mvnw spring-boot:run -Dspring-boot.run.profiles=api      # port 8080. DEMO_MEMBER=demo@example.com turns the demo on
cd backend && ./mvnw spring-boot:run -Dspring-boot.run.profiles=worker   # port 8081
cd web && npm install && npm run dev                                     # port 5173
```

| Check | Command |
|---|---|
| Backend, against real PostgreSQL, Kafka and Redis | `cd backend && ./mvnw verify` |
| Dashboard | `cd web && npm run check && npm test && npm run build` |
| SDK | `cd sdk && npm ci && npm run check && npm test && npm run build` |
| Simulator | `cd simulator && npm test` |

`bin/admin` runs the administration commands without Docker, after `./mvnw package`.
