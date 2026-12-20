# evm-funding-lab

Español: [README-ES.md](README-ES.md). Design notes: [README.md](README.md).

Portfolio lab. A Java API accepts a withdrawal, queues it, and a worker settles it through `LabVault` on **Sepolia** (chain id `11155111`).

This is not an exchange, it does not custody third-party funds, and it does not run on mainnet. There is no UI, no authentication, and one rail.

If `ETH_RPC_URL`, `CHAIN_ID`, `SIGNER_PRIVATE_KEY`, or `VAULT_ADDRESS` is missing, or `CHAIN_ID` is `0`, the worker keeps the stub rail. `tx_hash` is then `stub:{id}`. A mainnet chain id aborts startup.

## What it does

1. `POST /withdrawals` stores the request in Postgres as `accepted` and pushes `uuid:1` to Redis. The response does not wait for the transaction. A create returns `201`.
2. The worker claims the attempt, moves the row to `processing`, and settles it.
3. `GET /withdrawals/{id}` returns the current state: `accepted → processing → settled | failed`.

Postgres is the source of truth. The chain only records the settlement.

| Piece | On this host |
| --- | --- |
| API | `http://127.0.0.1:8080` (`PORT`) |
| Postgres and Redis | Native, same host as `solana-funding-lab`. This unit does not start them |
| Process | User systemd, unit `evm-funding-lab.service` |
| Network | Sepolia, chain id `11155111`, or the stub |
| Token | `LabToken` (`LAB`, 18 decimals), minted into `LabVault` by `scripts/deploy-testnet.sh` |

`amount` is a positive integer string in base units. With 18 decimals, `"1000000000000000000"` is 1 LAB. `token` and `to` are `0x` plus 40 hex digits. The on-chain hash is keccak256 of the UTF-8 `Idempotency-Key`. The contract does not hash it again. `used[bytes32]` is set before the transfer, so a second `withdraw` with the same hash reverts `AlreadyUsed`.

## Idempotency

The client generates the `Idempotency-Key` (one UUID per request) and sends it again on retry.

| Case | Result |
| --- | --- |
| First time, valid body | `201` and the resource in `accepted` |
| Same key and same body | `200` with the same `id` and the current state. No second row and no second transaction |
| Same key and a different body | `422` `{"error":"idempotency key already used with a different body"}` |
| Missing key, or an invalid body | `400` |
| `GET` of an unknown id | `404` `{"error":"withdrawal not found"}` |

The key is global. Two keys are two withdrawals, even when amount, token, and recipient match.

## Service

The JAR and the unit follow the same user-service pattern as `solana-funding-lab`: an `EnvironmentFile` for the local `.env`, `ExecStart` on the built artifact, logs in the journal.

```bash
cd backend && ./mvnw -DskipTests package
cp deploy/evm-funding-lab.service ~/.config/systemd/user/
systemctl --user daemon-reload
systemctl --user enable --now evm-funding-lab.service
systemctl --user status evm-funding-lab.service
journalctl --user -u evm-funding-lab.service -f
```

The `.env` is not versioned. The names are in `.env.example`. Postgres and Redis have to be up before the service. They are system units, not part of this lab.

```sql
create user evm_funding with password 'choose-one';
create database evm_funding_lab owner evm_funding;
```

Flyway applies `withdrawals` on startup. Put that password in `DB_PASSWORD`.

## Demo

`scripts/smoke.sh` checks health, the `201`, the replay `200`, the `422`, and polls until `settled`. With the stub it stops at `stub:{id}`. With a real hash it runs `cast tx` and `cast call used(bytes32)`.

```bash
export BASE=http://127.0.0.1:8080
export TOKEN=0x0000000000000000000000000000000000000001
export TO=0x0000000000000000000000000000000000000002
scripts/smoke.sh
```

On Sepolia, `TOKEN` is the logged token address and `TO` is the recipient. Deploy, then point the process at the vault:

```bash
set -a
source .env
set +a
scripts/deploy-testnet.sh
```

The script refuses chain ids `1`, `10`, `56`, `137`, `8453`, `42161`, and `43114`. After it logs `token`, `vault`, and `chain`, set `VAULT_ADDRESS`, `CHAIN_ID`, and restart the unit.

`cast keccak` of the key is the hash stored in `used`. For the fixture string `idem-key-1` that hash is `0x725f93d687ea9f7711becb4038efae6cf67dd0aac1f175edb3094663eb051c97`.

No Sepolia transaction has been sent from this host. Without the RPC and the signer, the running path is the stub.

## Same request, other stack

`solana-funding-lab` is the same withdrawal on Solana devnet, already runnable on this host.

| | This lab | `solana-funding-lab` |
| --- | --- | --- |
| HTTP | `POST` and `GET /withdrawals`, `GET /health` | Same routes |
| States | `accepted → processing → settled \| failed` | Same |
| Idempotency | `201`, replay `200`, conflict `422`, missing key `400` | Same codes |
| Body | `amount`, `token`, `to` | `amount`, `mint`, `destination` |
| Settlement field | `tx_hash` | `settlement_ref` |
| Queue payload | `uuid:attempt`, attempt starts at 1 | Same payload |
| Anti-replay | `LabVault.used[bytes32]`, keccak256 of the UTF-8 key | Memo `sfl:` plus the SHA-256 of the key |
| Chain | Sepolia `11155111`, or the stub | Devnet |
| Process | Java 21, Spring Boot 3, user systemd | Rust, user systemd |
