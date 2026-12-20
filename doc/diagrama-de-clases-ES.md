# Diagrama de clases

Fuente de diseño: `parametros-proyecto.md`. Los nombres de este diagrama son los del código.

El recurso es el retiro (`Withdrawal`). `WithdrawalController` es el borde HTTP. Postgres, detrás de `WithdrawalStore`, es la fuente de verdad. El worker liquida una sola vez. La idempotencia, el pedido y `SettlementPort` son Java puro: el framework no decide esas reglas.

## Modelo

```mermaid
classDiagram
    direction TB

    class HealthController {
        +health() HealthView
    }

    class WithdrawalController {
        +create(idempotencyKey, body) WithdrawalView
        +get(id) WithdrawalView
    }

    class WithdrawalService {
        +accept(key, request) AcceptResult
        +find(id) Withdrawal
    }

    class AcceptResult {
        <<sealed>>
        Created
        Replay
    }

    class IdempotencyEvaluator {
        +evaluate(incomingHash, storedHash) IdempotencyDecision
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
    }

    class WithdrawalStatus {
        <<enumeration>>
        ACCEPTED
        PROCESSING
        SETTLED
        FAILED
    }

    class WithdrawalStore {
        <<interface>>
        +findById(id) Optional
        +findByIdempotencyKey(key) Optional
        +insertAccepted(withdrawal) InsertOutcome
        +claimAttempt(id, attempt) Optional
        +markSettled(id, attempt, txHash) boolean
        +markFailed(id, attempt) boolean
    }

    class PgWithdrawalStore
    class WithdrawalQueue {
        <<interface>>
        +enqueue(job) void
        +take(timeout) WithdrawalJob
    }

    class RedisWithdrawalQueue
    class WithdrawalJob {
        +UUID withdrawalId
        +int attempt
    }

    class WithdrawalWorkerRunner {
        +run() void
    }

    class WithdrawalWorker {
        +handle(job) void
    }

    class SettlementPort {
        <<interface>>
        +settle(withdrawal) SettlementResult
    }

    class SettlementConfiguration {
        +settlementPort() SettlementPort
    }

    class EvmSettlementAdapter
    class StubSettlement
    class SettlementResult {
        <<sealed>>
        Confirmed
        Transient
        Definitive
    }

    class LabVault {
        <<Solidity>>
        +withdraw(to, amount, idempotencyHash)
        +used(bytes32) bool
    }

    class LabToken {
        <<Solidity>>
        +transfer(to, amount) bool
    }

    WithdrawalController --> WithdrawalService
    WithdrawalService --> IdempotencyEvaluator
    WithdrawalService --> WithdrawalStore
    WithdrawalService --> WithdrawalQueue
    WithdrawalService --> AcceptResult
    Withdrawal --> WithdrawalStatus
    IdempotencyEvaluator --> IdempotencyDecision
    PgWithdrawalStore ..|> WithdrawalStore
    RedisWithdrawalQueue ..|> WithdrawalQueue
    WithdrawalQueue --> WithdrawalJob
    WithdrawalWorkerRunner --> WithdrawalWorker
    WithdrawalWorker --> WithdrawalStore
    WithdrawalWorker --> WithdrawalQueue
    WithdrawalWorker --> SettlementPort
    SettlementConfiguration --> SettlementPort
    EvmSettlementAdapter ..|> SettlementPort
    StubSettlement ..|> SettlementPort
    EvmSettlementAdapter --> LabVault
    EvmSettlementAdapter --> SettlementResult
    LabVault --> LabToken : transfiere
```

## Responsabilidad por tipo

| Tipo | Capa | Responsabilidad |
| --- | --- | --- |
| `HealthController` | API Spring | `GET /health` responde `{"status":"up"}`. No toca Postgres, Redis ni la RPC. |
| `WithdrawalController` | API Spring | `POST /withdrawals` y `GET /withdrawals/{id}`. Un alta responde `201`. Un replay responde `200`. No espera el recibo. |
| `WithdrawalService` | Aplicación | Acepta, replay o `422`. Encola `WithdrawalJob.first` solo cuando el insert es nuevo. |
| `IdempotencyEvaluator` | Aplicación | Compara el hash del body entrante con el guardado: `REPLAY` o `CONFLICT`. |
| `Withdrawal` | Dominio | Pedido persistido. `txHash` queda vacío hasta `settled`. |
| `WithdrawalStore` | Puerto | Lectura, insert y transiciones. La única implementación es `PgWithdrawalStore`. |
| `WithdrawalQueue` | Puerto | Cola de `uuid:attempt`. La única implementación es `RedisWithdrawalQueue`. No es fuente de verdad. |
| `WithdrawalWorkerRunner` | Proceso | Hilo `withdrawal-worker`. Hace `take` sobre Redis y llama a `handle`. Arranca si `app.worker.enabled` es true. |
| `WithdrawalWorker` | Worker | `claimAttempt`, luego `settle`. Cierra en `settled` o `failed`. Tope de 3 intentos. |
| `SettlementPort` | Aplicación | El worker depende de este puerto. No conoce web3j ni el stub. |
| `SettlementConfiguration` | Spring | Si falta RPC, chain id, clave o vault, o si el chain id es `0`, publica `StubSettlement`. Un chain id de mainnet aborta el arranque. |
| `StubSettlement` | Riel | Confirma con `stub:{id}`. No está registrado solo: lo publica la configuración. |
| `EvmSettlementAdapter` | web3j | `withdraw(to, amount, idempotencyHash)` en la testnet. El hash es keccak256 de la key en UTF-8. |
| `SettlementResult` | Dominio | `Confirmed`, `Transient` o `Definitive`. El worker no tiene un cuarto caso. |
| `LabVault` | Solidity 0.8.24 | Marca `used[bytes32]` antes de transferir. El segundo `withdraw` del mismo hash revierte `AlreadyUsed`. |
| `LabToken` | Solidity 0.8.24 | ERC-20 de lab, símbolo `LAB`, 18 decimales. El dueño mintea. |

`HealthController` no participa del agregado `Withdrawal`.

## Reglas que el código cierra

- **Un pedido por key.** `idempotency_key` es única. El replay devuelve esa fila. Una carrera de insert relee la fila ganadora.
- **Un body por key.** `BodyFingerprint` es el SHA-256 de `amount`, `token` y `to`. Body distinto: `422`. Sin key: `400`. No hay fila ni mensaje.
- **Una liquidación.** `IdempotencyHash` es el keccak256 de la key en UTF-8. El contrato no lo vuelve a hashear. `used[hash]` corta la segunda transferencia.
- **Estados.** `accepted → processing → settled | failed`.
- **`amount` es texto en unidades base.** Entero positivo, sin punto flotante, como máximo `uint256`.
- **`tx_hash` nace vacío** y se escribe al pasar a `settled`. En `failed` sigue vacío. El stub escribe `stub:{id}`.
- **Tres intentos.** `claimAttempt` sube `attempts`. Un transitorio reencola `attempt + 1` hasta 3. El cuarto no existe: el tercero que falla cierra `failed`. Un definitivo cierra en ese intento.

## Qué no entra en este modelo

UI, OAuth, Kafka, multi-tenant, account abstraction, bridge, mainnet y un segundo recurso que no sea `/withdrawals`.
