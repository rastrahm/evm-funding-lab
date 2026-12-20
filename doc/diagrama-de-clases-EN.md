# Class diagram

Design source: `parametros-proyecto.md`. The names in this diagram are the names in the code.

The resource is the withdrawal (`Withdrawal`). `WithdrawalController` is the HTTP edge. Postgres, behind `WithdrawalStore`, is the source of truth. The worker settles once. Idempotency, the withdrawal, and `SettlementPort` are plain Java: the framework does not decide those rules.

## Model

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
    LabVault --> LabToken : transfers
```

## Responsibility by type

| Type | Layer | Responsibility |
| --- | --- | --- |
| `HealthController` | Spring API | `GET /health` returns `{"status":"up"}`. It does not touch Postgres, Redis, or the RPC. |
| `WithdrawalController` | Spring API | `POST /withdrawals` and `GET /withdrawals/{id}`. A create returns `201`. A replay returns `200`. It does not wait for the receipt. |
| `WithdrawalService` | Application | Accept, replay, or `422`. Enqueues `WithdrawalJob.first` only when the insert is new. |
| `IdempotencyEvaluator` | Application | Compares the incoming body hash with the stored one: `REPLAY` or `CONFLICT`. |
| `Withdrawal` | Domain | Persisted request. `txHash` stays empty until `settled`. |
| `WithdrawalStore` | Port | Reads, the insert, and the transitions. The only implementation is `PgWithdrawalStore`. |
| `WithdrawalQueue` | Port | Queue of `uuid:attempt`. The only implementation is `RedisWithdrawalQueue`. It is not the source of truth. |
| `WithdrawalWorkerRunner` | Process | Thread `withdrawal-worker`. It `take`s from Redis and calls `handle`. It starts when `app.worker.enabled` is true. |
| `WithdrawalWorker` | Worker | `claimAttempt`, then `settle`. Closes as `settled` or `failed`. Cap of 3 attempts. |
| `SettlementPort` | Application | The worker depends on this port. It does not know web3j or the stub. |
| `SettlementConfiguration` | Spring | If the RPC, chain id, key, or vault is missing, or the chain id is `0`, it publishes `StubSettlement`. A mainnet chain id aborts startup. |
| `StubSettlement` | Rail | Confirms with `stub:{id}`. It is not self-registered: the configuration publishes it. |
| `EvmSettlementAdapter` | web3j | `withdraw(to, amount, idempotencyHash)` on the testnet. The hash is keccak256 of the UTF-8 key. |
| `SettlementResult` | Domain | `Confirmed`, `Transient`, or `Definitive`. The worker has no fourth case. |
| `LabVault` | Solidity 0.8.24 | Sets `used[bytes32]` before the transfer. A second `withdraw` of the same hash reverts `AlreadyUsed`. |
| `LabToken` | Solidity 0.8.24 | Lab ERC-20, symbol `LAB`, 18 decimals. The owner mints. |

`HealthController` is outside the `Withdrawal` aggregate.

## Rules the code closes

- **One request per key.** `idempotency_key` is unique. A replay returns that row. An insert race re-reads the winning row.
- **One body per key.** `BodyFingerprint` is the SHA-256 of `amount`, `token`, and `to`. A different body is `422`. A missing key is `400`. There is no row and no message.
- **One settlement.** `IdempotencyHash` is the keccak256 of the UTF-8 key. The contract does not hash it again. `used[hash]` stops the second transfer.
- **States.** `accepted → processing → settled | failed`.
- **`amount` is text in base units.** A positive integer, no floating point, at most `uint256`.
- **`tx_hash` starts empty** and is written on the move to `settled`. It stays empty on `failed`. The stub writes `stub:{id}`.
- **Three attempts.** `claimAttempt` increases `attempts`. A transient result enqueues `attempt + 1` up to 3. There is no fourth: the third failure closes `failed`. A definitive result closes on that attempt.

## Outside this model

UI, OAuth, Kafka, multi-tenant, account abstraction, a bridge, mainnet, and any resource other than `/withdrawals`.
