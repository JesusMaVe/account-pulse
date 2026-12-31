# account-pulse

[English](README.md)

Cuando una empresa deja de usar tu producto, muchas veces te enteras cuando cancela. account-pulse lo muestra antes: mide cómo usan un producto B2B las empresas clientes completas, y cuáles están perdiendo usuarios.

![Las cuentas de un espacio de trabajo, primero las que más usuarios perdieron](docs/images/accounts.png)

> Los datos de la demo son simulados. "Fieldnote" y sus clientes no existen.

También tiene tendencias, retención semanal y embudos en los que distintas personas de la misma empresa pueden completar cada paso:

![Un embudo de cuatro pasos, contado por usuario](docs/images/funnel.png)

## Cómo funciona

```mermaid
flowchart LR
  sdk[SDK o servidor] -->|eventos| api[API]
  api -->|202 cuando Kafka confirma| kafka[(Kafka)]
  kafka --> worker[Worker]
  worker -->|una transacción| pg[(PostgreSQL)]
  worker -.->|mensajes inválidos| dlt[(Mensajes apartados)]
  pg --> api
  redis[(Redis)] <-->|límite de peticiones, respuestas en caché| api
  api --> dashboard[Dashboard]
```

- **Un evento aceptado no se pierde y cuenta una sola vez.** La API responde solo cuando Kafka lo tiene, y la base de datos descarta las copias.
- **Un espacio de trabajo nunca ve los datos de otro.** Lo garantiza PostgreSQL, además de cada consulta.
- **Hay un solo nodo de Kafka: si se pierde su disco, se pierden los eventos que aún no estaban guardados.** Es un límite asumido de la demo.

## Resultados medidos

En una MacBook Air (M1, 8 GB) con todo funcionando en ella. No son la capacidad de la demo pública.

| | |
|---|---|
| Eventos guardados de forma sostenida | [12,500 por segundo](bench/capacity/README.md), con un p95 de 19 ms |
| Primer límite | PostgreSQL, a partir de unos 15,000 por segundo |
| Matar el worker, Redis, Kafka, PostgreSQL o la API bajo carga | [0 eventos aceptados perdidos, 0 contados dos veces](bench/failures/README.md) |
| Resumen con 2 millones de eventos | [869 ms antes de optimizar, 230 ms después](bench/queries/README.md) |

Por qué está construido así: [decisiones](docs/adr), con sus alternativas y cuándo debería cambiar cada una (en inglés).

## Probarlo

Necesitas Docker, y Node 22 o posterior para el simulador.

```sh
docker compose -f infra/compose.yaml --profile app up -d --build --wait

# Los comandos de administración se ejecutan en un contenedor temporal
admin() { docker compose -f infra/compose.yaml --profile app run --rm --no-deps -T -e SPRING_PROFILES_ACTIVE=admin api "$@"; }
admin create-workspace demo "Fieldnote (simulated data)"
admin create-member demo demo@example.com               # para el botón "Open the demo"
admin create-key demo import                            # copia la clave que muestra
IMPORT_KEY=imp_... node simulator/simulate.js import    # 6 meses de historial
admin set-account-names demo demo-accounts.json
```

Abre <http://localhost:8080> y elige **Open the demo**.

Está hecho con Java 17, Spring Boot, Kafka, PostgreSQL, Redis, Svelte 5 y TypeScript. Cómo desarrollar cada parte y qué contiene cada carpeta está en el [README en inglés](README.md#what-is-in-each-folder).
