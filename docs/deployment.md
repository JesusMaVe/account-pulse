# Deployment on Railway

One project with six services in the same environment. Only `api` has a public domain; the rest are reachable only through the private network.

| Service | Source | Volume |
|---|---|---|
| `postgres` | Railway's PostgreSQL | Its own |
| `kafka` | Image `apache/kafka:4.4.0` | `/var/lib/kafka` |
| `redis` | Image `redis:8.12.2-alpine3.23`, with the command in `infra/compose.yaml` | |
| `api` | This repository, `/Dockerfile` | |
| `worker` | This repository, `/Dockerfile` | |
| `simulator` | This repository, root directory `/simulator`, cron `*/10 * * * *`, no restarts | |

## Before you start

Set the usage limit of the Railway workspace to **$30 per month**. A hard limit stops the services when it is reached, so also set an alert below it.

## Variables

`kafka`. The data goes in a folder inside the volume because Kafka refuses to start if it finds other files, such as `lost+found`:

```
RAILWAY_RUN_UID=0
KAFKA_NODE_ID=1
KAFKA_PROCESS_ROLES=broker,controller
KAFKA_LISTENERS=PLAINTEXT://:9092,CONTROLLER://:9093
KAFKA_ADVERTISED_LISTENERS=PLAINTEXT://${{RAILWAY_PRIVATE_DOMAIN}}:9092
KAFKA_LISTENER_SECURITY_PROTOCOL_MAP=PLAINTEXT:PLAINTEXT,CONTROLLER:PLAINTEXT
KAFKA_CONTROLLER_LISTENER_NAMES=CONTROLLER
KAFKA_CONTROLLER_QUORUM_VOTERS=1@localhost:9093
KAFKA_LOG_DIRS=/var/lib/kafka/data
KAFKA_OFFSETS_TOPIC_REPLICATION_FACTOR=1
KAFKA_TRANSACTION_STATE_LOG_REPLICATION_FACTOR=1
KAFKA_TRANSACTION_STATE_LOG_MIN_ISR=1
KAFKA_AUTO_CREATE_TOPICS_ENABLE=false
KAFKA_LOG_RETENTION_HOURS=72
KAFKA_HEAP_OPTS=-Xms256m -Xmx384m
```

`api` and `worker`, changing only the profile. The health check of both is `/actuator/health/readiness`:

```
SPRING_PROFILES_ACTIVE=api
DATABASE_URL=jdbc:postgresql://${{postgres.PGHOST}}:${{postgres.PGPORT}}/${{postgres.PGDATABASE}}
DATABASE_USER=${{postgres.PGUSER}}
DATABASE_PASSWORD=${{postgres.PGPASSWORD}}
KAFKA_BOOTSTRAP_SERVERS=${{kafka.RAILWAY_PRIVATE_DOMAIN}}:9092
REDIS_URL=redis://${{redis.RAILWAY_PRIVATE_DOMAIN}}:6379
```

Only `api`, to let anyone open the demo:

```
DEMO_MEMBER=demo@example.com
```

`simulator`:

```
API_URL=https://${{api.RAILWAY_PUBLIC_DOMAIN}}
INGESTION_KEY=   (sealed variable, from the next step)
```

## Load the demo

Run the commands inside the `api` service, which has access to the database:

```sh
railway ssh --service api
SPRING_PROFILES_ACTIVE=admin java -jar account-pulse.jar create-workspace demo "Fieldnote (simulated data)"
SPRING_PROFILES_ACTIVE=admin java -jar account-pulse.jar create-member demo demo@example.com
SPRING_PROFILES_ACTIVE=admin java -jar account-pulse.jar create-key demo import
SPRING_PROFILES_ACTIVE=admin java -jar account-pulse.jar create-key demo ingestion https://<api domain>
```

Then import the history from your computer, name the accounts and revoke the import key:

```sh
API_URL=https://<api domain> IMPORT_KEY=imp_... node simulator/simulate.js import
SPRING_PROFILES_ACTIVE=admin java -jar account-pulse.jar set-account-names demo demo-accounts.json   # inside api
SPRING_PROFILES_ACTIVE=admin java -jar account-pulse.jar revoke-key <import key prefix>              # inside api
```

After that, each push to `main` deploys again once CI passes, if **Wait for CI** is on.

## The simulator

It runs as a cron job because it only needs memory for a few seconds. Each run sends the last 6 hours, and the server drops what it already had, so a failed or late run leaves no gap shorter than that.

Its events depend only on the date and a seed. It generates about 620,000 in 13 months, so the demo reaches the limit of 2 million after about 3 years. Deleting partitions older than 13 months (#6) removes even that.

## Size and cost

Measured locally with Docker Compose and 6 months of history (about 300,000 events). These figures must be repeated in Railway after deploying.

| | Memory | Disk |
|---|---|---|
| API | 236 MB | |
| Worker | 241 MB | |
| PostgreSQL | 180 MB | 119 MB, 414 bytes per event with indexes and rollups |
| Kafka | 420 MB | 99 MB, just after importing all the history |
| **Total** | **1.1 GB** | |

- **Memory:** at $10 per GB, it costs about $11 per month. The $30 budget covers close to 3 GB, less what CPU uses.
- **Disk:** 2 million events would take about 0.8 GB of the 5 GB that a volume has on the Hobby plan.
