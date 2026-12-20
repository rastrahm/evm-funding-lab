# Flowchart

Design source: `parametros-proyecto.md`. The decisions below are the ones in the code.

The order between processes, without branches, is in [diagrama-de-flujo-EN.md](diagrama-de-flujo-EN.md).

There are two algorithms: HTTP intake, synchronous and off-chain, and the worker, asynchronous and with one settlement.

## Intake: `POST /withdrawals`

```mermaid
flowchart TD
    inicio([Start POST /withdrawals]) --> key{Idempotency-Key present?}
    key -- No --> r400[Respond 400]
    r400 --> fin([End])
    key -- Yes --> existe{A request already has that key?}
    existe -- No --> guardar[Persist accepted with the body hash]
    guardar --> encolar[Enqueue uuid:1]
    encolar --> ok[Respond 201 with that id]
    ok --> fin
    existe -- Yes --> mismo{Body matches the stored one?}
    mismo -- Yes --> replay[Respond 200 with the same id]
    replay --> fin
    mismo -- No --> r422[Respond 422]
    r422 --> fin
```

| Condition | Effect | Persistence and queue |
| --- | --- | --- |
| No `Idempotency-Key` | `400` `Idempotency-Key header is required` | No insert and no enqueue |
| New key and a valid body | `201`, new `id`, status `accepted` | One row and one `uuid:1` message |
| Same key and same body | `200`, the same `id` and the current status | No second row and no second message |
| Same key and a different body | `422` | The original row stays as it is |
| Unreadable body, or an invalid id on `GET` | `400` | No insert |

The `201` does not wait for `tx_hash`. Settlement continues in the worker. An insert that loses the unique-key race re-reads the winning row and becomes a replay or a `422`.

## Worker

The message is `uuid:attempt`. Attempt 1 comes from the accept. A retry enqueues the next attempt.

```mermaid
flowchart TD
    inicio([uuid:attempt arrives]) --> leer[Read the row]
    leer --> falta{Row exists?}
    falta -- No --> fin([End])
    falta -- Yes --> terminal{settled or failed?}
    terminal -- Yes --> fin
    terminal -- No --> claim{claimAttempt takes the attempt?}
    claim -- No --> fin
    claim -- Yes --> rail[SettlementPort.settle]
    rail --> resultado{Result}
    resultado -- Confirmed --> settled[markSettled with tx_hash]
    settled --> fin
    resultado -- Definitive --> failed[markFailed]
    failed --> fin
    resultado -- Transient --> cupo{attempt >= 3?}
    cupo -- Yes --> failed
    cupo -- No --> reintento[Enqueue uuid:attempt+1]
    reintento --> fin
```

`claimAttempt` is a compare-and-set. Attempt 1 moves `accepted` with `attempts = 0` to `processing` with `attempts = 1`. A later attempt moves forward only when the status is `processing` and `attempts` is the previous attempt. If another thread already took it, `claimAttempt` is empty and this thread does not call the rail.

The adapter checks `used[hash]`, not the worker. If the hash is already used, the adapter recovers `tx_hash` from the `WithdrawalSettled` log and returns `Confirmed`. The worker only sees `Confirmed`, `Transient`, or `Definitive`.

## How a second settlement is avoided

1. Postgres allows one row per `Idempotency-Key`, and the API enqueues only when the insert is new.
2. If the row is already `settled` or `failed`, the worker returns without calling the rail.
3. `claimAttempt` lets one handler through per attempt. `markSettled` and `markFailed` require that same `attempts` value.
4. If a retry arrives after a mined transaction, `used[idempotencyHash]` reverts the second transfer and the adapter closes with the original hash.
5. A transient result re-enqueues while the attempt is below 3. Attempt 3 failing, or a definitive error, leaves the row `failed`.

## `GET /withdrawals/{id}`

It does not decide settlement. An id that is not a UUID returns `400`. A missing row returns `404` `withdrawal not found`. When the row exists, the response is `id`, `amount`, `token`, `to`, `status`, and `tx_hash`. `tx_hash` is null until `settled`.
