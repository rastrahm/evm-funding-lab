# Diagrama de clases

Fuente: `parametros-proyecto.md`. Modelo de diseño de la v1. El repositorio todavía no tiene código: estas clases describen el sistema a construir, no tipos ya implementados.

El recurso de dominio es el retiro (`Withdrawal`). La API Spring lo acepta, Postgres es la fuente de verdad y el worker liquida una sola vez contra un vault de laboratorio en testnet. Los controllers son el único borde Spring del pedido: la idempotencia y la liquidación no dependen de anotaciones del framework.

## Modelo

```mermaid
classDiagram
    direction TB

    class HealthController {
        +health() String
    }

    class WithdrawalController {
        +create(idempotencyKey, body) WithdrawalView
        +get(id) WithdrawalView
    }

    class WithdrawalService {
        +accept(key, body) Withdrawal
        +find(id) Withdrawal
    }

    class IdempotencyEvaluator {
        +evaluate(key, bodyHash, existing) IdempotencyDecision
    }

    class IdempotencyDecision {
        <<enumeration>>
        CREATED
        REPLAY
        CONFLICT
    }

    class Withdrawal {
        +UUID id
        +String idempotencyKey
        +String bodyHash
        +String amount
        +String token
        +String to
        +WithdrawalStatus status
        +String txHash
        +int attempts
        +Instant createdAt
        +Instant updatedAt
    }

    class WithdrawalStatus {
        <<enumeration>>
        ACCEPTED
        PROCESSING
        SETTLED
        FAILED
    }

    class WithdrawalRepository {
        <<interface>>
        +insert(withdrawal) Withdrawal
        +findById(id) Withdrawal
        +findByIdempotencyKey(key) Withdrawal
        +compareAndSetStatus(id, from, to, txHash) boolean
    }

    class WithdrawalQueue {
        <<interface>>
        +enqueue(withdrawalId) void
    }

    class WithdrawalWorker {
        +onMessage(withdrawalId) void
    }

    class EvmSettlementPort {
        <<interface>>
        +settle(to, amount, idempotencyHash) SettlementResult
    }

    class EvmSettlementAdapter {
        +settle(to, amount, idempotencyHash) SettlementResult
    }

    class StubSettlementAdapter {
        +settle(to, amount, idempotencyHash) SettlementResult
    }

    class SettlementResult {
        +boolean confirmed
        +String txHash
        +FailureKind failureKind
    }

    class FailureKind {
        <<enumeration>>
        NONE
        TRANSIENT
        DEFINITIVE
    }

    class LabVault {
        <<Solidity>>
        +withdraw(to, amount, idempotencyHash)
        +used(bytes32) bool
    }

    class LabErc20 {
        <<Solidity>>
        +transfer(to, amount) bool
    }

    WithdrawalController --> WithdrawalService
    WithdrawalService --> IdempotencyEvaluator
    WithdrawalService --> WithdrawalRepository
    WithdrawalService --> WithdrawalQueue
    Withdrawal --> WithdrawalStatus
    IdempotencyEvaluator --> IdempotencyDecision
    WithdrawalWorker --> WithdrawalRepository
    WithdrawalWorker --> WithdrawalQueue
    WithdrawalWorker --> EvmSettlementPort
    EvmSettlementAdapter ..|> EvmSettlementPort
    StubSettlementAdapter ..|> EvmSettlementPort
    EvmSettlementAdapter --> LabVault
    EvmSettlementAdapter --> SettlementResult
    SettlementResult --> FailureKind
    LabVault --> LabErc20 : transfiere
```

## Responsabilidad por tipo

| Tipo | Capa | Responsabilidad |
| --- | --- | --- |
| `HealthController` | API Spring | `GET /health`. Solo liveness. |
| `WithdrawalController` | API Spring | `POST /withdrawals` y `GET /withdrawals/:id`. No espera el recibo on-chain. |
| `WithdrawalService` | Aplicación | Acepta el pedido o rechaza la key. Encola solo cuando el pedido es nuevo. |
| `IdempotencyEvaluator` | Aplicación | Misma key y mismo body → `REPLAY`. Misma key y body distinto → `CONFLICT`. Key nueva → `CREATED`. |
| `Withdrawal` | Dominio | Pedido persistido: identidad, cuerpo, estado y `txHash` cuando queda `settled`. |
| `WithdrawalRepository` | Postgres | Única fila por `idempotencyKey`. Transiciones de estado comparando el estado previo. |
| `WithdrawalQueue` | Redis | Transporta el `id`. No es fuente de verdad. |
| `WithdrawalWorker` | Worker | Pasa a `processing`, llama al puerto de liquidación y cierra en `settled` o `failed`. |
| `EvmSettlementPort` | Aplicación | Puerto para cambiar el riel stub por el adapter real sin tocar el worker. |
| `StubSettlementAdapter` | Worker | Riel falso de la fase 2, antes de haber RPC. |
| `EvmSettlementAdapter` | web3j | Arma `withdraw(to, amount, idempotencyHash)` contra la testnet documentada. |
| `LabVault` | Solidity 0.8.24 | Dispenser de lab. `used[bytes32]` impide una segunda liquidación del mismo hash. |
| `LabErc20` | Solidity | Token de lab propio, o el token de faucet que se documente. |

`HealthController` no participa del agregado `Withdrawal`.

## Decisiones que el spec obliga

- **Un pedido por key.** `idempotencyKey` es única en Postgres. El replay devuelve esa fila; no inserta otra.
- **Un body por key.** `bodyHash` permite distinguir replay (`mismo id`) de conflicto (`422`). Sin key, la API responde `400` y no persiste.
- **Una liquidación on-chain.** `idempotencyHash` sale de la `Idempotency-Key` (`keccak256`). El vault guarda `used[hash]` y no vuelve a transferir.
- **Estados.** Solo `accepted → processing → settled | failed`.
- **`amount` es texto en unidades mínimas del token.** No hay punto flotante.
- **`txHash` nace vacío** y se completa al pasar a `settled`.
- **`attempts` existe para el tope de reintentos.** El spec pide reintentos acotados en error transitorio y `failed` en error definitivo. El número del tope queda abierto hasta la fase 2.

## Qué no entra en este modelo

UI, OAuth, Kafka, multi-tenant, account abstraction, bridge, mainnet y un segundo recurso que no sea `/withdrawals`.
