# Project plan

Source: `parametros-proyecto.md`.

This file does not execute phases. Phases 0 through 4 are in the tree, each one after an explicit request. Parameters the spec left open were closed in the code and are listed below.

## Goal

A hostable lab that shows an EVM withdrawal:

`accepted → processing → settled`, with `tx_hash` on Sepolia (chain id `11155111`).

If the RPC, the chain id, the key, or the vault is missing, the same criterion accepts the stub. `tx_hash` is then `stub:{id}`. The README says this is a lab testnet: it is not mainnet and it is not an exchange.

The HTTP contract and the states match `solana-funding-lab` and the off-chain side of `nest-settlement-lab`.

## v1 scope

| In | Out |
| --- | --- |
| Java 21 + Spring Boot 3 API | UI, OAuth, KYC |
| Postgres as the source of truth | Kafka, multi-tenant |
| Redis and a purpose-built worker | Mainnet and real custody |
| HTTP idempotency and one settlement | Bridge, full account abstraction |
| `LabVault` and `LabToken` in Foundry `0.8.24`, with `used[bytes32]` | Merging this repo into `evm-smart-contracts-suite` |
| JAR, user systemd unit, native Postgres and Redis, checklist, and README | Solana inside this repo |

Code and commits are in English. Documentation is `-ES` / `-EN` pairs.

## Closed parameters

| Parameter | Closed in | Value in the code |
| --- | --- | --- |
| Build | Phase 0 | Maven, `backend/pom.xml`, Spring Boot `3.5.16` |
| Postgres access | Phase 0 | Spring Data JDBC, SQL in `PgWithdrawalStore`, Flyway `V1__create_withdrawals.sql` |
| Queue | Phase 2 | Redis, list `evm-funding-lab:withdrawals`, a private `BLPOP` loop. The message is `uuid:attempt` |
| Retry cap | Phase 2 | 3. A transient result enqueues the next attempt. A definitive result, or attempt 3, becomes `failed` |
| Network and `chainId` | Phase 3 | Sepolia, `11155111`. Chain id `0` or incomplete configuration keeps the stub. Mainnet aborts startup |
| Token | Phase 3 | `LabToken`, symbol `LAB`, 18 decimals, minted into the vault |
| Chain client | Phase 3 | web3j `4.14.0` |
| HTTP create | Phase 1 | `201` on create, `200` on replay |
| License | Still open | No license was published. The spec only suggests MIT |

## Layout

```
evm-funding-lab/
├── parametros-proyecto.md
├── README.md
├── README-EN.md
├── README-ES.md
├── .env.example
├── deploy/evm-funding-lab.service
├── doc/
├── backend/
├── contracts/
└── scripts/
```

## Phases

```mermaid
flowchart LR
    f0[Phase 0 Skeleton] --> f1[Phase 1 HTTP and idempotency]
    f1 --> f2[Phase 2 Worker and stub]
    f0 --> c[Foundry contract]
    c --> f3[Phase 3 Testnet adapter]
    f2 --> f3
    f3 --> f4[Phase 4 Server and README]
```

| Phase | What is in the tree | Done when |
| --- | --- | --- |
| 0 | Spring Boot, `GET /health`, `withdrawals` schema | The process starts, `/health` returns `{"status":"up"}`, and Flyway created the table |
| 1 | `POST /withdrawals`, `GET /withdrawals/{id}` | Same key and same body: `200` and the same `id`. Different body: `422`. No key: `400` |
| 2 | Worker, states, and `StubSettlement` | `accepted → processing → settled \| failed` without an RPC. A retry does not settle twice |
| 3 | `LabVault`, `LabToken`, and `EvmSettlementAdapter` | The contract rejects a second `withdraw` of the same hash. Without an RPC the stub remains |
| 4 | JAR, systemd unit, `scripts/`, README | `accepted → settled` can be shown with `tx_hash`, or with the stub |

### Phase 0 — Skeleton

Done. Java 21, Spring Boot 3, thin controllers, native Postgres, a table with a unique key, the body hash, `amount`, `token`, `to`, status, an empty `tx_hash`, attempts, and timestamps.

### Phase 1 — HTTP and idempotency

Done. `201` / `200` / `422` / `400`. The evaluator compares body hashes. API tests, including a concurrent create.

### Phase 2 — Worker and stub

Done. A private thread, not a Spring listener. Cap of 3. The stub confirms `stub:{id}`. A test shows that eight concurrent jobs call the rail once.

### Phase 3 — Contract and testnet

Done in the repo. Foundry `0.8.24`, `used[bytes32]` before `transfer`, four Foundry tests. The adapter recovers `tx_hash` when the hash was already used. No Sepolia transaction was sent: the key and the RPC are missing, so the active path is the stub.

### Phase 4 — Server and demo

Done as artifacts. `backend/target/backend-0.1.0-SNAPSHOT.jar`, `deploy/evm-funding-lab.service`, `scripts/deploy-testnet.sh`, and `scripts/smoke.sh`. The unit is not enabled on this host. Postgres requires a password and the `evm_funding` role still has to be created. The README compares this lab with `solana-funding-lab` because that lab can already be shown on the same host.

## Milestones

| Milestone | Evidence |
| --- | --- |
| H0 | `/health` and the Flyway schema, covered by a test |
| H1 | `201`, `200`, and `422` covered by tests |
| H2 | Stub run and the no-double-settle test |
| H3 | Four Foundry tests of `used`. A real Sepolia `tx_hash` was not issued; the stub is written |
| H4 | Unit, scripts, and a README that does not claim mainnet. The on-server demo waits for the role and, for a real hash, the RPC |

## Risks

| Risk | Effect | What the code does |
| --- | --- | --- |
| Unstable testnet RPC | No real `tx_hash` | Stub when configuration is missing |
| Retry after a mined transaction | A second transfer | `used[bytes32]` and, if it reverts `AlreadyUsed`, the adapter recovers the log |
| Repeated key with another body | Two settlements | `422` before enqueue |
| Key or `.env` in git | Published secret | `.gitignore` for env, PEM, and Anvil `31337` broadcasts |
| Presenting the lab as custody | The README overstates the scope | Fixed wording: testnet / lab |

## Portfolio order

`solana-funding-lab` is already demonstrable on this host. This repo reuses the same `/withdrawals` resource and the same states. The comparison is in the README.

## Global done criterion

The service can show a withdrawal `accepted → settled` with `tx_hash` on Sepolia, or a documented stub when the RPC is absent. The artifacts are in the tree. The user unit was not enabled and there was no broadcast.

## Documentation

| Español | English |
| --- | --- |
| [diagrama-de-clases-ES.md](diagrama-de-clases-ES.md) | [diagrama-de-clases-EN.md](diagrama-de-clases-EN.md) |
| [diagrama-de-flujo-ES.md](diagrama-de-flujo-ES.md) | [diagrama-de-flujo-EN.md](diagrama-de-flujo-EN.md) |
| [flujograma-ES.md](flujograma-ES.md) | [flujograma-EN.md](flujograma-EN.md) |
| [casos-de-uso-ES.md](casos-de-uso-ES.md) | [casos-de-uso-EN.md](casos-de-uso-EN.md) |
| [planificacion-del-proyecto-ES.md](planificacion-del-proyecto-ES.md) | [planificacion-del-proyecto-EN.md](planificacion-del-proyecto-EN.md) |
