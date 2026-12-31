# account-pulse

Account-centric product analytics for B2B SaaS. It shows how whole customer companies use a product, and which ones are losing end users.

```
SDK or server ──> API ──> Kafka ──> worker ──> PostgreSQL ──> API ──> dashboard
                   │        └─ events.dlt (invalid messages)
                   ├─ Redis (rate limit, cached answers)
                   └─ 202 only after Kafka acknowledges
```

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
