# Diagrama de flujo

Fuente de diseño: `parametros-proyecto.md`. El camino de abajo es el que ejecuta el código.

Muestra quién intercambia qué en el camino `accepted → settled` contra `LabVault`. Las ramas están en [flujograma-ES.md](flujograma-ES.md).

Postgres guarda el pedido. Redis solo transporta `uuid:attempt`. El cliente no queda bloqueado en `eth_sendRawTransaction`.

Si faltan `ETH_RPC_URL`, `CHAIN_ID`, `SIGNER_PRIVATE_KEY` o `VAULT_ADDRESS`, o si `CHAIN_ID` es `0`, `SettlementConfiguration` publica `StubSettlement` en el mismo puerto. El worker no cambia. `tx_hash` queda `stub:{id}` y no hay RPC.

## Componentes

```mermaid
flowchart LR
    Solicitante[Solicitante]
    API[API Spring Boot]
    DB[(Postgres)]
    Cola[Redis]
    Worker[Worker]
    Adapter[EvmSettlementAdapter]
    Vault[LabVault]
    Token[LabToken]
    RPC[RPC Sepolia]

    Solicitante -->|POST y GET /withdrawals| API
    API -->|pedido, estado, tx_hash| DB
    API -->|encola uuid:1| Cola
    Cola -->|entrega uuid:attempt| Worker
    Worker -->|processing, settled, failed| DB
    Worker -->|settle withdrawal| Adapter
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
    participant Adapter as EvmSettlementAdapter
    participant Vault as LabVault

    Solicitante->>API: POST /withdrawals + Idempotency-Key
    API->>DB: no hay fila para esa key
    API->>DB: insertar accepted
    API->>Cola: encolar uuid:1
    API-->>Solicitante: 201, id y accepted

    Cola->>Worker: entregar uuid:attempt
    Worker->>DB: claimAttempt, processing
    Worker->>Adapter: settle(withdrawal)
    Adapter->>Vault: withdraw(to, amount, keccak256 de la key)
    Vault-->>Adapter: transferencia y used marcado
    Adapter-->>Worker: Confirmed + txHash
    Worker->>DB: markSettled y guardar tx_hash

    Solicitante->>API: GET /withdrawals/{id}
    API->>DB: leer la fila
    API-->>Solicitante: settled y tx_hash
```

## Qué cruza cada flecha

| Tramo | Dato | Qué no cruza |
| --- | --- | --- |
| Solicitante → API | `Idempotency-Key`, `amount`, `token`, `to` | La transacción firmada |
| API → Postgres | Fila `accepted`, con el SHA-256 del body | El recibo de la red |
| API → Redis | `uuid:1` en la primera vez | El cuerpo como fuente de verdad |
| Worker → puerto | El `Withdrawal` ya reclamado | Una segunda key |
| Adapter → vault | `withdraw(to, amount, idempotencyHash)` en Sepolia, chain id `11155111` | Fondos de mainnet |
| Worker → Postgres | `settled` y `tx_hash`, o `failed` | Un estado fuera de los cuatro |

`GET /health` no entra en este flujo: no lee retiros, no toca la cola y no llama a la RPC.
