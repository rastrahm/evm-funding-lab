# Use cases

Design source: `parametros-proyecto.md`. v1 scope: a withdrawal pipeline in an EVM lab. It is not an exchange and it is not a custodian.

The status codes and the types are the ones in the code, including the ones the spec left open.

## Actors

| Actor | Kind | What they do in v1 |
| --- | --- | --- |
| Client | Person or external system | Asks for a withdrawal and reads its status |
| Worker | System | Takes `uuid:attempt` from Redis and settles it |
| Lab operator | Person | Builds the JAR, deploys the testnet contract, and runs the smoke |
| LabVault | Contract | Transfers `LabToken` once per hash |
| Testnet RPC | External system | Accepts the transaction and returns the receipt. Sepolia, chain id `11155111` |

## Diagram

```mermaid
flowchart LR
    client([Client])
    operator([Lab operator])
    worker([Worker])
    vault([LabVault])
    rpc([Sepolia RPC])

    uc01[UC-01 Request a withdrawal]
    uc02[UC-02 Read a withdrawal]
    uc03[UC-03 Read health]
    uc04[UC-04 Process a withdrawal]
    uc05[UC-05 Settle on the testnet]
    uc06[UC-06 Retry a transient error]
    uc07[UC-07 Close as failed]
    uc08[UC-08 Deploy and show the lab]

    client --- uc01
    client --- uc02
    client --- uc03
    operator --- uc03
    operator --- uc08
    worker --- uc04
    uc04 -->|includes| uc05
    uc06 -.->|extends| uc04
    uc07 -.->|extends| uc04
    uc05 --- vault
    uc05 --- rpc
    uc08 --- vault
```

## UC-01 Request a withdrawal

| | |
| --- | --- |
| Actor | Client |
| Precondition | The API and Postgres answer |
| Trigger | `POST /withdrawals` |

**Main flow**

1. The client sends `Idempotency-Key`, `amount`, `token`, and `to`.
2. The system checks that the key does not exist.
3. It stores the request as `accepted` and enqueues `uuid:1`.
4. It responds `201` with that `id`. `tx_hash` is null. It does not wait for the transaction.

**Alternatives**

- **1a. No key.** Responds `400`. There is no row and no message.
- **1b. Invalid body.** Responds `400`. There is no row.
- **2a. Same key and same body.** Responds `200` with the same `id` and the current status. It does not create another request and it does not enqueue.
- **2b. Same key and a different body.** Responds `422`. The existing row stays as it is.

**Postcondition of the main flow.** One `accepted` row and a single `uuid:1` message for that key.

## UC-02 Read a withdrawal

| | |
| --- | --- |
| Actor | Client |
| Precondition | The client knows the `id` returned by UC-01 |
| Trigger | `GET /withdrawals/{id}` |

**Main flow**

1. The system reads the row in Postgres.
2. It returns `id`, `amount`, `token`, `to`, `status`, and `tx_hash`.
3. `tx_hash` has a value when the status is `settled`. Until then it is null.

**Alternative.** The id is not a UUID: `400`. There is no row: `404` `withdrawal not found`.

**Postcondition.** No write. This case does not settle and does not re-enqueue.

## UC-03 Read health

| | |
| --- | --- |
| Actors | Client, lab operator |
| Trigger | `GET /health` |

**Main flow.** The API responds `{"status":"up"}`. It does not read withdrawals, it does not touch Redis, and it does not call the RPC.

## UC-04 Process a withdrawal

| | |
| --- | --- |
| Actor | Worker |
| Precondition | Redis has a `uuid:attempt`. Attempt 1 belongs to an `accepted` request |
| Trigger | `WithdrawalWorkerRunner` delivers the message |
| Includes | UC-05 |

**Main flow**

1. The worker reads the row. If it does not exist, it returns.
2. If the row is already `settled` or `failed`, it returns without calling the rail.
3. `claimAttempt` moves it to `processing` and sets `attempts` to the number in the message. If the compare-and-set loses, it returns.
4. It runs UC-05.
5. If the port returns `Confirmed`, `markSettled` stores `tx_hash`.

**Postcondition.** The request is `settled`, or it continues as UC-06 or UC-07.

## UC-05 Settle on the testnet

| | |
| --- | --- |
| Actor | Worker, through `SettlementPort` |
| Systems | `LabVault`, `LabToken`, Sepolia RPC |
| Precondition | Request in `processing`. `CHAIN_ID` `11155111`, with RPC, key, and `VAULT_ADDRESS` |

**Main flow**

1. The adapter computes `idempotencyHash` as keccak256 of the UTF-8 `Idempotency-Key`.
2. If the request token is not the vault token, it returns `Definitive` and UC-07 follows.
3. If `used[hash]` is already true, it does not transfer again. It recovers `tx_hash` from the `WithdrawalSettled` log and returns `Confirmed`.
4. If the hash is free, it calls `withdraw(to, amount, idempotencyHash)`. The vault sets the hash and then transfers.
5. The adapter returns `Confirmed` and `tx_hash`.

**Alternative.** One of the four chain settings is missing, or `CHAIN_ID` is `0`. The port is `StubSettlement` and it confirms `stub:{id}` without an RPC. A mainnet chain id does not reach this case: the process does not start.

**Postcondition.** At most one transfer for that key.

## UC-06 Retry a transient error

| | |
| --- | --- |
| Actor | Worker |
| Relation | Extends UC-04 |
| Trigger | `SettlementResult.Transient` with `attempt` below 3 |

**Flow.** It enqueues `uuid:` plus the next attempt. It does not open another request or another hash. `attempts` is already the value of this attempt because of `claimAttempt`.

**Postcondition.** The row stays `processing`. There is still one key.

## UC-07 Close as failed

| | |
| --- | --- |
| Actor | Worker |
| Relation | Extends UC-04 |
| Trigger | `SettlementResult.Definitive`, or a transient result with `attempt` equal to 3 |

**Flow.** `markFailed` leaves the row `failed`. It does not enqueue again. `tx_hash` stays null.

**Postcondition.** The request is terminal.

## UC-08 Deploy and show the lab

| | |
| --- | --- |
| Actor | Lab operator |
| Precondition | The JAR, the unit `deploy/evm-funding-lab.service`, `scripts/deploy-testnet.sh`, and `scripts/smoke.sh` are in the repo. Native Postgres and Redis are up |

**Main flow**

1. Create the `evm_funding` role and the `evm_funding_lab` database. Flyway applies `withdrawals` on startup.
2. With `ETH_RPC_URL` and `SIGNER_PRIVATE_KEY`, run `scripts/deploy-testnet.sh`. Put `VAULT_ADDRESS` and `CHAIN_ID` in `.env`.
3. Install the JAR with the user unit.
4. Run `scripts/smoke.sh`: `/health`, the `201`, the replay `200`, the `422`, and the `GET` until `settled`. With a real hash, the script continues with `cast`.

**Alternative.** Without an RPC or without a key, the same smoke ends `settled` with `stub:{id}`. The README says so. It is not presented as mainnet or as custody of client funds. The Sepolia deploy has not been run on this host: the key and the RPC are missing.

## Traceability

| Case | HTTP contract or piece | Status it leaves |
| --- | --- | --- |
| UC-01 | `POST /withdrawals` | `accepted`, or no row |
| UC-02 | `GET /withdrawals/{id}` | No change |
| UC-03 | `GET /health` | No change |
| UC-04 + UC-05 | Worker, `SettlementPort`, `LabVault.withdraw` | `settled` + `tx_hash` |
| UC-06 | Worker + Redis | `processing`, next `uuid:attempt` |
| UC-07 | Worker + Postgres | `failed`, `tx_hash` null |
| UC-08 | JAR, systemd, Foundry, `scripts/` | Sepolia demo, or the documented stub |

## Outside these cases

Mainnet, real custody, KYC, a UI, OAuth, Kafka, multi-tenant, account abstraction, a cross-chain bridge, and any rail other than this lab EVM. Solana and the multi-rail live in `solana-funding-lab` and `pasarela`.
