# Flow diagram

Design source: `parametros-proyecto.md`. The path below is the one the code runs.

It shows who exchanges what on the `accepted → settled` path against `LabVault`. The branches are in [flujograma-EN.md](flujograma-EN.md).

Postgres stores the request. Redis only carries `uuid:attempt`. The client does not block on `eth_sendRawTransaction`.

If `ETH_RPC_URL`, `CHAIN_ID`, `SIGNER_PRIVATE_KEY`, or `VAULT_ADDRESS` is missing, or `CHAIN_ID` is `0`, `SettlementConfiguration` publishes `StubSettlement` on the same port. The worker does not change. `tx_hash` becomes `stub:{id}` and there is no RPC.

## Components

```mermaid
flowchart LR
    Client[Client]
    API[Spring Boot API]
    DB[(Postgres)]
    Queue[Redis]
    Worker[Worker]
    Adapter[EvmSettlementAdapter]
    Vault[LabVault]
    Token[LabToken]
    RPC[Sepolia RPC]

    Client -->|POST and GET /withdrawals| API
    API -->|request, status, tx_hash| DB
    API -->|enqueue uuid:1| Queue
    Queue -->|deliver uuid:attempt| Worker
    Worker -->|processing, settled, failed| DB
    Worker -->|settle withdrawal| Adapter
    Adapter -->|withdraw| Vault
    Adapter -->|read receipt| RPC
    Vault -->|transfer| Token
```

## Happy-path sequence

```mermaid
sequenceDiagram
    actor Client
    participant API as Spring Boot API
    participant DB as Postgres
    participant Queue as Redis
    participant Worker
    participant Adapter as EvmSettlementAdapter
    participant Vault as LabVault

    Client->>API: POST /withdrawals + Idempotency-Key
    API->>DB: no row for that key
    API->>DB: insert accepted
    API->>Queue: enqueue uuid:1
    API-->>Client: 201, id and accepted

    Queue->>Worker: deliver uuid:attempt
    Worker->>DB: claimAttempt, processing
    Worker->>Adapter: settle(withdrawal)
    Adapter->>Vault: withdraw(to, amount, keccak256 of the key)
    Vault-->>Adapter: transfer and used set
    Adapter-->>Worker: Confirmed + txHash
    Worker->>DB: markSettled and store tx_hash

    Client->>API: GET /withdrawals/{id}
    API->>DB: read the row
    API-->>Client: settled and tx_hash
```

## What each arrow carries

| Hop | Data | What does not cross |
| --- | --- | --- |
| Client → API | `Idempotency-Key`, `amount`, `token`, `to` | The signed transaction |
| API → Postgres | An `accepted` row, with the SHA-256 of the body | The chain receipt |
| API → Redis | `uuid:1` on the first accept | The body as the source of truth |
| Worker → port | The claimed `Withdrawal` | A second key |
| Adapter → vault | `withdraw(to, amount, idempotencyHash)` on Sepolia, chain id `11155111` | Mainnet funds |
| Worker → Postgres | `settled` and `tx_hash`, or `failed` | A status outside the four |

`GET /health` is outside this flow: it does not read withdrawals, it does not touch the queue, and it does not call the RPC.
