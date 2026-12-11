# Diagrama de flujo

Fuente: `parametros-proyecto.md`.

Este documento muestra **quién intercambia qué, y en qué orden**, en el camino feliz `accepted → settled`. Las ramas (key ausente, conflicto, reintento, fallo) están en `doc/flujograma.md`.

Postgres guarda el pedido. Redis solo avisa al worker. El cliente no queda bloqueado en `eth_sendRawTransaction`.

## Componentes

```mermaid
flowchart LR
    Solicitante[Solicitante]
    API[API Spring Boot]
    DB[(Postgres)]
    Cola[Redis]
    Worker[Worker]
    Adapter[Adapter web3j]
    Vault[LabVault]
    Token[ERC-20 de lab]
    RPC[RPC testnet]

    Solicitante -->|POST y GET /withdrawals| API
    API -->|pedido, estado, tx_hash| DB
    API -->|encola el id| Cola
    Cola -->|entrega el id| Worker
    Worker -->|processing, settled, failed| DB
    Worker -->|settle| Adapter
    Adapter -->|withdraw| Vault
    Adapter -->|lee recibo| RPC
    Vault -->|transfer| Token
```

## Secuencia del camino feliz

```mermaid
sequenceDiagram
    actor Solicitante
    participant API as API Spring Boot
    participant DB as Postgres
    participant Cola as Redis
    participant Worker
    participant Adapter as Adapter web3j
    participant Vault as LabVault

    Solicitante->>API: POST /withdrawals + Idempotency-Key
    API->>DB: no hay fila para esa key
    API->>DB: insertar pedido accepted
    API->>Cola: encolar id
    API-->>Solicitante: id y estado accepted

    Cola->>Worker: entregar id
    Worker->>DB: marcar processing
    Worker->>Adapter: settle(to, amount, idempotencyHash)
    Adapter->>Vault: withdraw(to, amount, idempotencyHash)
    Vault-->>Adapter: transferencia y hash marcado used
    Adapter-->>Worker: confirmado + txHash
    Worker->>DB: marcar settled y guardar tx_hash

    Solicitante->>API: GET /withdrawals/:id
    API->>DB: leer la fila
    API-->>Solicitante: settled y tx_hash
```

## Qué cruza cada flecha

| Tramo | Dato | Qué no cruza |
| --- | --- | --- |
| Solicitante → API | `Idempotency-Key`, `amount`, `token`, `to` | La transacción firmada |
| API → Postgres | Fila `accepted` con hash del body | El recibo de la red |
| API → Redis | `id` del pedido | El cuerpo completo como fuente de verdad |
| Worker → adapter | `to`, `amount`, `idempotencyHash` | Una segunda key distinta |
| Adapter → vault | `withdraw(to, amount, idempotencyHash)` en testnet | Fondos de mainnet |
| Worker → Postgres | `settled` y `tx_hash` | Un estado distinto de los cuatro del spec |

`GET /health` no entra en este flujo: no lee retiros ni toca la cola ni la red.
